use crate::theme::{
    self, with_alpha, DANGER_CRIMSON, OBSIDIAN_BG, OBSIDIAN_OUTLINE, OBSIDIAN_SURFACE,
    OBSIDIAN_SURFACE_ELEVATED, TEXT_CHALK, TEXT_MUTED, VAULT_EMERALD, VAULT_EMERALD_DARK,
    WARNING_AMBER,
};
use crate::ui;
use crate::ui::icons::{paint_icon_in_rect, MaterialIcon};
use eframe::egui::{self, Color32, FontId, Pos2, Rect, Rounding, Sense, Stroke, Vec2};
use obsidian_core::built_in_github_oauth_client_id;
use obsidian_core::crypto::{current_epoch_millis, generate_password};
use obsidian_core::github::{
    DeviceCodeChallenge, DevicePollOutcome, ProvisionedGitHubRepo, DEFAULT_VAULT_REPO,
};
use obsidian_core::models::{
    AppSecuritySettings, DecryptedItemData, DecryptedVaultItem, GitHubRepoConfig,
    PendingSyncCounts, SyncLogEntry, VaultCategory,
};
use obsidian_core::qr::{decode_qr_from_file, generate_qr_image, generate_recovery_card_png, parse_envelope};
use obsidian_core::vault::VaultService;
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{mpsc, Arc, Mutex};
use std::thread;
use std::time::{Duration, Instant};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum MainTab {
    Vault,
    Generator,
    Sync,
    Security,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum VaultFilter {
    All,
    Accounts,
    Notes,
    Files,
    Favorites,
}

impl VaultFilter {
    pub fn label(self) -> &'static str {
        match self {
            VaultFilter::All => "All",
            VaultFilter::Accounts => "Accounts",
            VaultFilter::Notes => "Notes",
            VaultFilter::Files => "Files",
            VaultFilter::Favorites => "Favorites",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum OnboardingTab {
    GitHubOrQr,
    LocalVault,
}

#[derive(Debug, Clone)]
pub enum DeviceAuthState {
    Idle,
    RequestingCode,
    WaitingForUser {
        challenge: DeviceCodeChallenge,
        interval_secs: u64,
    },
    ProvisioningRepo,
    ReadyForMasterPassword {
        provisioned: ProvisionedGitHubRepo,
    },
    Error(String),
}

pub struct LoginQrModalState {
    pub payload: String,
    pub repo_label: String,
    pub qr_texture: Option<egui::TextureHandle>,
    pub save_status: Option<(String, bool)>,
}

pub struct AccountEditorState {
    pub existing_id: Option<String>,
    pub title: String,
    pub username: String,
    pub password: String,
    pub show_password: bool,
    pub url: String,
    pub notes: String,
    pub tags_raw: String,
    pub is_favorite: bool,
}

pub struct NoteEditorState {
    pub existing_id: Option<String>,
    pub title: String,
    pub content: String,
    pub tags_raw: String,
    pub is_favorite: bool,
}

pub struct FileEditorState {
    pub existing_id: Option<String>,
    pub title: String,
    pub file_name: String,
    pub mime_type: String,
    pub selected_path: Option<PathBuf>,
    pub existing_base64: Option<String>,
    pub file_size_bytes: i64,
    pub notes: String,
    pub tags_raw: String,
    pub is_favorite: bool,
}

pub enum ActiveModal {
    None,
    ViewDetail {
        item_id: String,
        show_secret: bool,
    },
    EditAccount(AccountEditorState),
    EditNote(NoteEditorState),
    EditFile(FileEditorState),
    LoginQr(LoginQrModalState),
    ChangeMasterPassword {
        current: String,
        next: String,
        confirm: String,
        error: Option<String>,
    },
    ConfirmLogout,
}

pub enum AppEvent {
    Progress(String),
    VaultUnlocked {
        notice: String,
    },
    AuthError(String),
    OAuthChallengeReady {
        challenge: DeviceCodeChallenge,
    },
    OAuthIntervalUpdated(u64),
    OAuthProvisioningStarted,
    OAuthProvisioned {
        provisioned: ProvisionedGitHubRepo,
        for_sync_tab: bool,
    },
    OAuthError(String),
    SyncCompleted {
        action: String,
        summary: String,
        notes: Vec<String>,
    },
    SyncFailed {
        action: String,
        error: String,
    },
    ConnectionTested {
        ok: bool,
        message: String,
    },
    LoginQrGenerated {
        payload: String,
        repo_label: String,
    },
    PasswordChanged {
        re_encrypted: usize,
    },
    PasswordChangeError(String),
    Toast {
        message: String,
        is_error: bool,
    },
}

pub struct GeneratorState {
    pub length: usize,
    pub uppercase: bool,
    pub lowercase: bool,
    pub digits: bool,
    pub symbols: bool,
    pub exclude_ambiguous: bool,
    pub current: String,
    pub recent_history: Vec<String>,
}

impl Default for GeneratorState {
    fn default() -> Self {
        let mut g = Self {
            length: 20,
            uppercase: true,
            lowercase: true,
            digits: true,
            symbols: true,
            exclude_ambiguous: true,
            current: String::new(),
            recent_history: Vec::new(),
        };
        g.regenerate();
        g
    }
}

impl GeneratorState {
    pub fn regenerate(&mut self) {
        if !self.current.is_empty() && !self.recent_history.contains(&self.current) {
            self.recent_history.insert(0, self.current.clone());
            self.recent_history.truncate(8);
        }
        self.current = generate_password(
            self.length,
            self.uppercase,
            self.lowercase,
            self.digits,
            self.symbols,
            self.exclude_ambiguous,
        );
    }
}

pub struct ObsidianDesktopApp {
    pub service: Arc<Mutex<VaultService>>,
    pub tx: mpsc::Sender<AppEvent>,
    pub rx: mpsc::Receiver<AppEvent>,
    pub logo_texture: Option<egui::TextureHandle>,

    // Cached snapshot refreshed whenever vault state changes
    pub is_initialized: bool,
    pub is_unlocked: bool,
    pub github_config: GitHubRepoConfig,
    pub security_settings: AppSecuritySettings,
    pub items: Vec<DecryptedVaultItem>,
    pub pending_counts: PendingSyncCounts,

    // Navigation & filters
    pub current_tab: MainTab,
    pub fab_expanded: bool,
    pub search_query: String,
    pub selected_filter: VaultFilter,
    pub active_modal: ActiveModal,
    pub generator: GeneratorState,

    // Auth / Onboarding UI state
    pub onboarding_tab: OnboardingTab,
    pub unlock_password: String,
    pub show_unlock_password: bool,
    pub create_password: String,
    pub create_confirm: String,
    pub show_create_password: bool,
    pub oauth_master_password: String,
    pub oauth_master_confirm: String,
    pub scanned_qr_payload: Option<String>,
    pub qr_master_password: String,
    pub show_advanced_auth: bool,
    pub custom_oauth_client_id_input: String,
    pub manual_owner: String,
    pub manual_repo: String,
    pub manual_branch: String,
    pub manual_pat: String,
    pub manual_restore_password: String,
    pub show_manual_pat: bool,

    // OAuth Device Flow & Sync busy state
    pub device_auth: DeviceAuthState,
    pub oauth_cancel_flag: Option<Arc<AtomicBool>>,
    pub is_busy: bool,
    pub busy_message: String,
    pub auth_error: Option<String>,
    pub show_advanced_sync: bool,
    pub sync_connection_status: Option<(String, bool)>,
    pub sync_logs: Vec<SyncLogEntry>,

    // Toast & auto-lock
    pub toast: Option<(String, bool, Instant)>,
    pub last_activity: Instant,
}

impl ObsidianDesktopApp {
    pub fn new(cc: &eframe::CreationContext<'_>) -> Self {
        theme::apply_obsidian_theme(&cc.egui_ctx);
        let logo_texture = theme::load_brand_logo_texture(&cc.egui_ctx);
        let (tx, rx) = mpsc::channel();

        let service = VaultService::open_default().unwrap_or_else(|e| {
            let fallback = std::env::temp_dir().join("obsidian-vault-fallback");
            eprintln!("Failed to open default vault dir ({e}), using fallback {fallback:?}");
            VaultService::open_in_dir(&fallback).expect("open fallback vault storage")
        });

        let mut app = Self {
            service: Arc::new(Mutex::new(service)),
            tx,
            rx,
            logo_texture,
            is_initialized: false,
            is_unlocked: false,
            github_config: GitHubRepoConfig::default(),
            security_settings: AppSecuritySettings::default(),
            items: Vec::new(),
            pending_counts: PendingSyncCounts::default(),
            current_tab: MainTab::Vault,
            fab_expanded: false,
            search_query: String::new(),
            selected_filter: VaultFilter::All,
            active_modal: ActiveModal::None,
            generator: GeneratorState::default(),
            onboarding_tab: OnboardingTab::GitHubOrQr,
            unlock_password: String::new(),
            show_unlock_password: false,
            create_password: String::new(),
            create_confirm: String::new(),
            show_create_password: false,
            oauth_master_password: String::new(),
            oauth_master_confirm: String::new(),
            scanned_qr_payload: None,
            qr_master_password: String::new(),
            show_advanced_auth: false,
            custom_oauth_client_id_input: String::new(),
            manual_owner: String::new(),
            manual_repo: String::new(),
            manual_branch: "main".to_string(),
            manual_pat: String::new(),
            manual_restore_password: String::new(),
            show_manual_pat: false,
            device_auth: DeviceAuthState::Idle,
            oauth_cancel_flag: None,
            is_busy: false,
            busy_message: String::new(),
            auth_error: None,
            show_advanced_sync: false,
            sync_connection_status: None,
            sync_logs: Vec::new(),
            toast: None,
            last_activity: Instant::now(),
        };

        app.refresh_snapshot();
        app.custom_oauth_client_id_input = app.github_config.custom_oauth_client_id.clone();
        app.manual_owner = app.github_config.owner.clone();
        app.manual_repo = app.github_config.repo.clone();
        if !app.github_config.branch.is_empty() {
            app.manual_branch = app.github_config.branch.clone();
        }
        app
    }

    pub fn effective_oauth_client_id(&self) -> String {
        let input = self.custom_oauth_client_id_input.trim();
        if !input.is_empty() {
            return input.to_string();
        }
        let saved = self.github_config.custom_oauth_client_id.trim();
        if !saved.is_empty() {
            return saved.to_string();
        }
        built_in_github_oauth_client_id().to_string()
    }

    pub fn refresh_snapshot(&mut self) {
        if let Ok(svc) = self.service.lock() {
            self.is_initialized = svc.is_initialized().unwrap_or(false);
            self.is_unlocked = svc.is_unlocked();
            self.github_config = svc.get_github_config().unwrap_or_default();
            self.security_settings = svc.get_security_settings().unwrap_or_default();
            self.pending_counts = svc.pending_sync_counts().unwrap_or_default();
            self.items = if self.is_unlocked {
                svc.list_decrypted_items().unwrap_or_default()
            } else {
                Vec::new()
            };
        }
    }

    pub fn show_toast(&mut self, msg: impl Into<String>, is_error: bool) {
        self.toast = Some((msg.into(), is_error, Instant::now()));
    }

    pub fn append_sync_log(&mut self, action: impl Into<String>, detail: impl Into<String>, is_error: bool) {
        self.sync_logs.insert(
            0,
            SyncLogEntry {
                timestamp: current_epoch_millis(),
                action: action.into(),
                detail: detail.into(),
                is_error,
            },
        );
        self.sync_logs.truncate(40);
    }

    pub fn copy_to_clipboard(&mut self, ctx: &egui::Context, text: &str, notice: &str) {
        let mut ok = false;
        if let Ok(mut cb) = arboard::Clipboard::new() {
            if cb.set_text(text.to_owned()).is_ok() {
                ok = true;
            }
        }
        if !ok {
            ctx.copy_text(text.to_owned());
        }
        self.show_toast(notice, false);
    }

    pub fn lock_vault_now(&mut self) {
        if let Ok(mut svc) = self.service.lock() {
            svc.lock();
        }
        self.active_modal = ActiveModal::None;
        self.current_tab = MainTab::Vault;
        self.fab_expanded = false;
        self.generator.recent_history.clear();
        self.unlock_password.clear();
        self.refresh_snapshot();
        self.show_toast("Vault locked. Master Key wiped from RAM.", false);
    }

    pub fn logout_account_and_repository(&mut self) {
        self.cancel_oauth_flow();
        let logout_err = self
            .service
            .lock()
            .ok()
            .and_then(|mut svc| svc.logout_and_reset().err());
        if let Some(e) = logout_err {
            self.show_toast(format!("Logout failed: {e}"), true);
            return;
        }
        self.active_modal = ActiveModal::None;
        self.current_tab = MainTab::Vault;
        self.fab_expanded = false;
        self.generator.recent_history.clear();
        self.search_query.clear();
        self.selected_filter = VaultFilter::All;
        self.unlock_password.clear();
        self.create_password.clear();
        self.create_confirm.clear();
        self.oauth_master_password.clear();
        self.oauth_master_confirm.clear();
        self.scanned_qr_payload = None;
        self.qr_master_password.clear();
        self.manual_owner.clear();
        self.manual_repo.clear();
        self.manual_branch = "main".to_string();
        self.manual_pat.clear();
        self.manual_restore_password.clear();
        self.sync_connection_status = None;
        self.sync_logs.clear();
        self.auth_error = None;
        self.refresh_snapshot();
        self.show_toast(
            "Logged out. Local vault cache & GitHub session cleared.",
            false,
        );
    }

    // ---- Background Actions ----

    pub fn action_unlock(&mut self, ctx: &egui::Context) {
        let pwd = self.unlock_password.clone();
        if pwd.is_empty() {
            self.auth_error = Some("Enter your Master Password.".into());
            return;
        }
        self.is_busy = true;
        self.busy_message = "Deriving AES-256-GCM Master Key…".into();
        self.auth_error = None;

        let service = Arc::clone(&self.service);
        let tx = self.tx.clone();
        let ctx = ctx.clone();
        thread::spawn(move || {
            let res = service
                .lock()
                .map_err(|_| "Internal lock error".to_string())
                .and_then(|mut s| s.unlock_with_password(&pwd).map_err(|e| e.to_string()));
            match res {
                Ok(()) => {
                    let _ = tx.send(AppEvent::VaultUnlocked {
                        notice: "Vault unlocked.".into(),
                    });
                }
                Err(e) => {
                    let _ = tx.send(AppEvent::AuthError(e));
                }
            }
            ctx.request_repaint();
        });
    }

    pub fn action_create_local_vault(&mut self, ctx: &egui::Context) {
        if self.create_password.chars().count() < 8 {
            self.auth_error = Some("Master Password must be at least 8 characters.".into());
            return;
        }
        if self.create_password != self.create_confirm {
            self.auth_error = Some("Master Passwords do not match.".into());
            return;
        }
        let pwd = self.create_password.clone();
        self.is_busy = true;
        self.busy_message = "Creating AES-256-GCM vault (210,000 PBKDF2 iterations)…".into();
        self.auth_error = None;

        let service = Arc::clone(&self.service);
        let tx = self.tx.clone();
        let ctx = ctx.clone();
        thread::spawn(move || {
            let res = service
                .lock()
                .map_err(|_| "Internal lock error".to_string())
                .and_then(|mut s| s.create_new_vault(&pwd).map_err(|e| e.to_string()));
            match res {
                Ok(()) => {
                    let _ = tx.send(AppEvent::VaultUnlocked {
                        notice: "Vault created with AES-256-GCM encryption.".into(),
                    });
                }
                Err(e) => {
                    let _ = tx.send(AppEvent::AuthError(e));
                }
            }
            ctx.request_repaint();
        });
    }

    pub fn action_import_qr_file(&mut self, path: PathBuf) {
        self.auth_error = None;
        match decode_qr_from_file(&path) {
            Ok(raw_qr) => match parse_envelope(&raw_qr) {
                Ok(_) => {
                    self.scanned_qr_payload = Some(raw_qr);
                    self.qr_master_password.clear();
                    self.show_toast(
                        "Encrypted Login QR verified! Enter Master Password to restore.",
                        false,
                    );
                }
                Err(e) => {
                    self.auth_error = Some(e.to_string());
                }
            },
            Err(e) => {
                self.auth_error = Some(e.to_string());
            }
        }
    }

    pub fn action_restore_from_qr(&mut self, ctx: &egui::Context) {
        let Some(raw_qr) = self.scanned_qr_payload.clone() else {
            return;
        };
        let pwd = self.qr_master_password.clone();
        if pwd.is_empty() {
            self.auth_error = Some("Enter your Master Password to decrypt this Login QR.".into());
            return;
        }
        self.is_busy = true;
        self.busy_message = "Decrypting Login QR & restoring cloud vault…".into();
        self.auth_error = None;

        let service = Arc::clone(&self.service);
        let tx = self.tx.clone();
        let ctx = ctx.clone();
        thread::spawn(move || {
            let tx_prog = tx.clone();
            let ctx_prog = ctx.clone();
            let res = service
                .lock()
                .map_err(|_| "Internal lock error".to_string())
                .and_then(|mut s| {
                    s.restore_from_encrypted_login_qr(&raw_qr, &pwd, move |msg| {
                        let _ = tx_prog.send(AppEvent::Progress(msg));
                        ctx_prog.request_repaint();
                    })
                    .map_err(|e| e.to_string())
                });
            match res {
                Ok(sync_res) => {
                    let _ = tx.send(AppEvent::VaultUnlocked {
                        notice: format!("Vault restored via Login QR: {}", sync_res.summary),
                    });
                }
                Err(e) => {
                    let _ = tx.send(AppEvent::AuthError(e));
                }
            }
            ctx.request_repaint();
        });
    }

    pub fn action_restore_manual_pat(&mut self, ctx: &egui::Context) {
        let owner = self.manual_owner.clone();
        let repo = self.manual_repo.clone();
        let branch = self.manual_branch.clone();
        let pat = self.manual_pat.clone();
        let pwd = self.manual_restore_password.clone();

        self.is_busy = true;
        self.busy_message = "Restoring encrypted vault from GitHub…".into();
        self.auth_error = None;

        let service = Arc::clone(&self.service);
        let tx = self.tx.clone();
        let ctx = ctx.clone();
        thread::spawn(move || {
            let tx_prog = tx.clone();
            let ctx_prog = ctx.clone();
            let res = service
                .lock()
                .map_err(|_| "Internal lock error".to_string())
                .and_then(|mut s| {
                    s.restore_from_github(&owner, &repo, &branch, &pat, &pwd, move |msg| {
                        let _ = tx_prog.send(AppEvent::Progress(msg));
                        ctx_prog.request_repaint();
                    })
                    .map_err(|e| e.to_string())
                });
            match res {
                Ok(sync_res) => {
                    let _ = tx.send(AppEvent::VaultUnlocked {
                        notice: format!("Vault restored: {}", sync_res.summary),
                    });
                }
                Err(e) => {
                    let _ = tx.send(AppEvent::AuthError(e));
                }
            }
            ctx.request_repaint();
        });
    }

    pub fn action_start_github_oauth(&mut self, ctx: &egui::Context, for_sync_tab: bool) {
        self.cancel_oauth_flow();
        let client_id = self.effective_oauth_client_id();
        if client_id.is_empty() {
            let msg = "GitHub OAuth Client ID is not configured. Open Advanced Settings below and enter your GitHub OAuth App Client ID (with Device Flow enabled).";
            self.device_auth = DeviceAuthState::Error(msg.to_string());
            if for_sync_tab {
                self.show_advanced_sync = true;
            } else {
                self.show_advanced_auth = true;
            }
            return;
        }

        if let Ok(svc) = self.service.lock() {
            let _ = svc.save_custom_oauth_client_id(&client_id);
        }
        self.refresh_snapshot();

        self.device_auth = DeviceAuthState::RequestingCode;
        self.auth_error = None;
        let cancel = Arc::new(AtomicBool::new(false));
        self.oauth_cancel_flag = Some(Arc::clone(&cancel));

        let github = self.service.lock().map(|s| s.github().clone()).unwrap_or_default();
        let tx = self.tx.clone();
        let ctx = ctx.clone();

        thread::spawn(move || {
            let challenge = match github.request_device_code(&client_id) {
                Ok(c) => c,
                Err(e) => {
                    let _ = tx.send(AppEvent::OAuthError(e.to_string()));
                    ctx.request_repaint();
                    return;
                }
            };
            let mut interval_secs = challenge.interval_seconds.max(5);
            let _ = tx.send(AppEvent::OAuthChallengeReady {
                challenge: challenge.clone(),
            });
            ctx.request_repaint();

            // Poll GitHub until authorized, cancelled, or expired
            while current_epoch_millis() < challenge.expires_at_millis {
                // Cooperative 250ms sleep ticks for instant cancel
                let ticks = interval_secs * 4;
                for _ in 0..ticks {
                    if cancel.load(Ordering::Relaxed) {
                        return;
                    }
                    thread::sleep(Duration::from_millis(250));
                }
                if cancel.load(Ordering::Relaxed) {
                    return;
                }

                match github.poll_device_access_token_once(
                    &client_id,
                    &challenge.device_code,
                    interval_secs,
                ) {
                    DevicePollOutcome::Pending => continue,
                    DevicePollOutcome::SlowDown(next_iv) => {
                        interval_secs = next_iv;
                        let _ = tx.send(AppEvent::OAuthIntervalUpdated(next_iv));
                        ctx.request_repaint();
                    }
                    DevicePollOutcome::Authorized(token) => {
                        let _ = tx.send(AppEvent::OAuthProvisioningStarted);
                        ctx.request_repaint();
                        match github.provision_auto_vault_repository(&token, DEFAULT_VAULT_REPO) {
                            Ok(provisioned) => {
                                let _ = tx.send(AppEvent::OAuthProvisioned {
                                    provisioned,
                                    for_sync_tab,
                                });
                            }
                            Err(e) => {
                                let _ = tx.send(AppEvent::OAuthError(e.to_string()));
                            }
                        }
                        ctx.request_repaint();
                        return;
                    }
                    DevicePollOutcome::Expired => {
                        let _ = tx.send(AppEvent::OAuthError(
                            "Verification code expired. Start GitHub Sign-In again.".into(),
                        ));
                        ctx.request_repaint();
                        return;
                    }
                    DevicePollOutcome::Denied => {
                        let _ = tx.send(AppEvent::OAuthError(
                            "GitHub Sign-In was cancelled in browser.".into(),
                        ));
                        ctx.request_repaint();
                        return;
                    }
                    DevicePollOutcome::Failed(err) => {
                        let _ = tx.send(AppEvent::OAuthError(err));
                        ctx.request_repaint();
                        return;
                    }
                }
            }

            let _ = tx.send(AppEvent::OAuthError(
                "Verification code expired before authorization completed.".into(),
            ));
            ctx.request_repaint();
        });
    }

    pub fn cancel_oauth_flow(&mut self) {
        if let Some(flag) = self.oauth_cancel_flag.take() {
            flag.store(true, Ordering::Relaxed);
        }
        self.device_auth = DeviceAuthState::Idle;
    }

    pub fn action_complete_oauth_setup(&mut self, ctx: &egui::Context, provisioned: ProvisionedGitHubRepo) {
        let pwd = self.oauth_master_password.clone();
        let confirm = self.oauth_master_confirm.clone();
        if provisioned.has_remote_vault {
            if pwd.is_empty() {
                self.auth_error = Some("Enter your Master Password to decrypt your cloud vault.".into());
                return;
            }
        } else {
            if pwd.chars().count() < 8 {
                self.auth_error = Some("Master Password must be at least 8 characters.".into());
                return;
            }
            if pwd != confirm {
                self.auth_error = Some("Master Passwords do not match.".into());
                return;
            }
        }

        self.is_busy = true;
        self.busy_message = if provisioned.has_remote_vault {
            format!("Decrypting & restoring @{}/{}…", provisioned.owner, provisioned.repo)
        } else {
            format!("Creating & syncing @{}/{}…", provisioned.owner, provisioned.repo)
        };
        self.auth_error = None;

        let service = Arc::clone(&self.service);
        let tx = self.tx.clone();
        let ctx = ctx.clone();
        thread::spawn(move || {
            let tx_prog = tx.clone();
            let ctx_prog = ctx.clone();
            let res = service
                .lock()
                .map_err(|_| "Internal lock error".to_string())
                .and_then(|mut s| {
                    if provisioned.has_remote_vault {
                        s.complete_oauth_restore(&provisioned, &pwd, move |m| {
                            let _ = tx_prog.send(AppEvent::Progress(m));
                            ctx_prog.request_repaint();
                        })
                        .map(|r| format!("Vault restored: {}", r.summary))
                        .map_err(|e| e.to_string())
                    } else {
                        s.complete_oauth_new_vault(&provisioned, &pwd, move |m| {
                            let _ = tx_prog.send(AppEvent::Progress(m));
                            ctx_prog.request_repaint();
                        })
                        .map_err(|e| e.to_string())
                    }
                });
            match res {
                Ok(notice) => {
                    let _ = tx.send(AppEvent::VaultUnlocked { notice });
                }
                Err(e) => {
                    let _ = tx.send(AppEvent::AuthError(e));
                }
            }
            ctx.request_repaint();
        });
    }

    pub fn action_sync_pull(&mut self, ctx: &egui::Context) {
        if self.is_busy {
            return;
        }
        self.is_busy = true;
        self.busy_message = "Pulling encrypted records from GitHub…".into();
        let service = Arc::clone(&self.service);
        let tx = self.tx.clone();
        let ctx = ctx.clone();
        thread::spawn(move || {
            let tx_prog = tx.clone();
            let ctx_prog = ctx.clone();
            let res = service
                .lock()
                .map_err(|_| "Internal lock error".to_string())
                .and_then(|s| {
                    s.pull_from_github(move |msg| {
                        let _ = tx_prog.send(AppEvent::Progress(msg));
                        ctx_prog.request_repaint();
                    })
                    .map_err(|e| e.to_string())
                });
            match res {
                Ok(r) => {
                    let _ = tx.send(AppEvent::SyncCompleted {
                        action: "PULL".into(),
                        summary: r.summary,
                        notes: r.notes,
                    });
                }
                Err(e) => {
                    let _ = tx.send(AppEvent::SyncFailed {
                        action: "PULL ERR".into(),
                        error: e,
                    });
                }
            }
            ctx.request_repaint();
        });
    }

    pub fn action_sync_push(&mut self, ctx: &egui::Context) {
        if self.is_busy {
            return;
        }
        self.is_busy = true;
        self.busy_message = "Pushing encrypted records to GitHub…".into();
        let service = Arc::clone(&self.service);
        let tx = self.tx.clone();
        let ctx = ctx.clone();
        thread::spawn(move || {
            let tx_prog = tx.clone();
            let ctx_prog = ctx.clone();
            let res = service
                .lock()
                .map_err(|_| "Internal lock error".to_string())
                .and_then(|s| {
                    s.push_to_github(move |msg| {
                        let _ = tx_prog.send(AppEvent::Progress(msg));
                        ctx_prog.request_repaint();
                    })
                    .map_err(|e| e.to_string())
                });
            match res {
                Ok(r) => {
                    let _ = tx.send(AppEvent::SyncCompleted {
                        action: "PUSH".into(),
                        summary: r.summary,
                        notes: r.notes,
                    });
                }
                Err(e) => {
                    let _ = tx.send(AppEvent::SyncFailed {
                        action: "PUSH ERR".into(),
                        error: e,
                    });
                }
            }
            ctx.request_repaint();
        });
    }

    pub fn action_test_github_connection(&mut self, ctx: &egui::Context) {
        let owner = self.manual_owner.clone();
        let repo = self.manual_repo.clone();
        let branch = self.manual_branch.clone();
        let pat = self.manual_pat.clone();
        self.is_busy = true;
        self.busy_message = "Testing GitHub API access…".into();

        let service = Arc::clone(&self.service);
        let tx = self.tx.clone();
        let ctx = ctx.clone();
        thread::spawn(move || {
            let res = service
                .lock()
                .map_err(|_| "Internal lock error".to_string())
                .and_then(|s| {
                    s.test_github_connection(&owner, &repo, &branch, &pat)
                        .map_err(|e| e.to_string())
                });
            match res {
                Ok(ok) => {
                    let _ = tx.send(AppEvent::ConnectionTested {
                        ok: true,
                        message: ok.message,
                    });
                }
                Err(e) => {
                    let _ = tx.send(AppEvent::ConnectionTested {
                        ok: false,
                        message: e,
                    });
                }
            }
            ctx.request_repaint();
        });
    }

    pub fn action_generate_login_qr(&mut self, ctx: &egui::Context) {
        if !self.github_config.is_configured() {
            self.show_toast("Connect GitHub first before generating a Login QR.", true);
            return;
        }
        self.is_busy = true;
        self.busy_message = "Encrypting credentials into Login QR…".into();
        let repo_label = self.github_config.repo_label();
        let service = Arc::clone(&self.service);
        let tx = self.tx.clone();
        let ctx = ctx.clone();
        thread::spawn(move || {
            let res = service
                .lock()
                .map_err(|_| "Internal lock error".to_string())
                .and_then(|s| {
                    s.generate_encrypted_login_qr_payload()
                        .map_err(|e| e.to_string())
                });
            match res {
                Ok(payload) => {
                    let _ = tx.send(AppEvent::LoginQrGenerated {
                        payload,
                        repo_label,
                    });
                }
                Err(e) => {
                    let _ = tx.send(AppEvent::Toast {
                        message: e,
                        is_error: true,
                    });
                }
            }
            ctx.request_repaint();
        });
    }

    pub fn action_change_master_password(
        &mut self,
        ctx: &egui::Context,
        current: String,
        next: String,
        confirm: String,
    ) {
        if next.chars().count() < 8 {
            if let ActiveModal::ChangeMasterPassword { error, .. } = &mut self.active_modal {
                *error = Some("New Master Password must be at least 8 characters.".into());
            }
            return;
        }
        if next != confirm {
            if let ActiveModal::ChangeMasterPassword { error, .. } = &mut self.active_modal {
                *error = Some("New Master Passwords do not match.".into());
            }
            return;
        }
        self.is_busy = true;
        self.busy_message = "Re-encrypting all vault items with new Master Key…".into();

        let service = Arc::clone(&self.service);
        let tx = self.tx.clone();
        let ctx = ctx.clone();
        thread::spawn(move || {
            let res = service
                .lock()
                .map_err(|_| "Internal lock error".to_string())
                .and_then(|mut s| {
                    s.change_master_password(&current, &next)
                        .map_err(|e| e.to_string())
                });
            match res {
                Ok(count) => {
                    let _ = tx.send(AppEvent::PasswordChanged {
                        re_encrypted: count,
                    });
                }
                Err(e) => {
                    let _ = tx.send(AppEvent::PasswordChangeError(e));
                }
            }
            ctx.request_repaint();
        });
    }

    pub fn save_recovery_card_png_dialog(&mut self, payload: &str) {
        let ts = chrono::Local::now().format("%Y%m%d_%H%M%S");
        let default_name = format!("ObsidianVault_LoginQR_{ts}.png");
        let Some(dest) = rfd::FileDialog::new()
            .set_title("Save Encrypted Login QR Recovery Card")
            .set_file_name(&default_name)
            .add_filter("PNG Image", &["png"])
            .save_file()
        else {
            return;
        };

        match generate_recovery_card_png(payload, 760)
            .and_then(|png| {
                std::fs::write(&dest, png)
                    .map_err(|e| obsidian_core::VaultError::Storage(format!("Save failed: {e}")))
            }) {
            Ok(()) => {
                let msg = format!("Saved Recovery Card PNG to {}", dest.display());
                if let ActiveModal::LoginQr(st) = &mut self.active_modal {
                    st.save_status = Some((msg.clone(), false));
                }
                self.append_sync_log("QR SAVED", &msg, false);
                self.show_toast(msg, false);
            }
            Err(e) => {
                let msg = e.to_string();
                if let ActiveModal::LoginQr(st) = &mut self.active_modal {
                    st.save_status = Some((msg.clone(), true));
                }
                self.show_toast(msg, true);
            }
        }
    }

    // ---- Event Loop Pump ----

    fn poll_events(&mut self, ctx: &egui::Context) {
        while let Ok(ev) = self.rx.try_recv() {
            match ev {
                AppEvent::Progress(msg) => {
                    self.busy_message = msg;
                }
                AppEvent::VaultUnlocked { notice } => {
                    self.is_busy = false;
                    self.busy_message.clear();
                    self.auth_error = None;
                    self.unlock_password.clear();
                    self.create_password.clear();
                    self.create_confirm.clear();
                    self.oauth_master_password.clear();
                    self.oauth_master_confirm.clear();
                    self.qr_master_password.clear();
                    self.manual_restore_password.clear();
                    self.scanned_qr_payload = None;
                    self.device_auth = DeviceAuthState::Idle;
                    self.last_activity = Instant::now();
                    self.refresh_snapshot();
                    self.manual_owner = self.github_config.owner.clone();
                    self.manual_repo = self.github_config.repo.clone();
                    if !self.github_config.branch.is_empty() {
                        self.manual_branch = self.github_config.branch.clone();
                    }
                    self.show_toast(notice, false);
                }
                AppEvent::AuthError(err) => {
                    self.is_busy = false;
                    self.busy_message.clear();
                    self.auth_error = Some(err);
                }
                AppEvent::OAuthChallengeReady { challenge, .. } => {
                    let iv = challenge.interval_seconds;
                    self.copy_to_clipboard(
                        ctx,
                        &challenge.user_code,
                        &format!("Code {} copied! Opening GitHub in browser…", challenge.user_code),
                    );
                    let _ = open::that(&challenge.verification_uri);
                    self.device_auth = DeviceAuthState::WaitingForUser {
                        challenge,
                        interval_secs: iv,
                    };
                }
                AppEvent::OAuthIntervalUpdated(iv) => {
                    if let DeviceAuthState::WaitingForUser { interval_secs, .. } =
                        &mut self.device_auth
                    {
                        *interval_secs = iv;
                    }
                }
                AppEvent::OAuthProvisioningStarted => {
                    self.device_auth = DeviceAuthState::ProvisioningRepo;
                }
                AppEvent::OAuthProvisioned {
                    provisioned,
                    for_sync_tab,
                } => {
                    if for_sync_tab {
                        // Already unlocked in Sync tab: save OAuth connection immediately & sync!
                        let save_res = self
                            .service
                            .lock()
                            .map_err(|_| "Lock error".to_string())
                            .and_then(|s| {
                                s.connect_oauth_to_active_vault(&provisioned)
                                    .map_err(|e| e.to_string())
                            });
                        self.device_auth = DeviceAuthState::Idle;
                        match save_res {
                            Ok(()) => {
                                self.refresh_snapshot();
                                self.manual_owner = self.github_config.owner.clone();
                                self.manual_repo = self.github_config.repo.clone();
                                self.manual_branch = self.github_config.branch.clone();
                                let msg = format!(
                                    "Connected to @{}/{} ({}).",
                                    provisioned.owner, provisioned.repo, provisioned.branch
                                );
                                self.append_sync_log("OAUTH", &msg, false);
                                self.show_toast(msg, false);
                                if provisioned.has_remote_vault {
                                    self.action_sync_pull(ctx);
                                } else {
                                    self.action_sync_push(ctx);
                                }
                            }
                            Err(e) => {
                                self.show_toast(e, true);
                            }
                        }
                    } else {
                        self.device_auth = DeviceAuthState::ReadyForMasterPassword { provisioned };
                    }
                }
                AppEvent::OAuthError(err) => {
                    self.device_auth = DeviceAuthState::Error(err);
                }
                AppEvent::SyncCompleted {
                    action,
                    summary,
                    notes,
                } => {
                    self.is_busy = false;
                    self.busy_message.clear();
                    self.refresh_snapshot();
                    self.append_sync_log(action, &summary, false);
                    for n in notes {
                        self.append_sync_log("NOTE", n, false);
                    }
                    self.show_toast(summary, false);
                }
                AppEvent::SyncFailed { action, error } => {
                    self.is_busy = false;
                    self.busy_message.clear();
                    self.refresh_snapshot();
                    self.append_sync_log(action, &error, true);
                    self.show_toast(error, true);
                }
                AppEvent::ConnectionTested { ok, message } => {
                    self.is_busy = false;
                    self.busy_message.clear();
                    self.sync_connection_status = Some((message.clone(), ok));
                    self.append_sync_log(if ok { "TEST OK" } else { "TEST ERR" }, &message, !ok);
                    self.show_toast(message, !ok);
                }
                AppEvent::LoginQrGenerated {
                    payload,
                    repo_label,
                } => {
                    self.is_busy = false;
                    self.busy_message.clear();
                    let qr_texture = generate_qr_image(&payload, 520).ok().map(|rgba| {
                        let size = [rgba.width() as usize, rgba.height() as usize];
                        let color_img =
                            egui::ColorImage::from_rgba_unmultiplied(size, rgba.as_raw());
                        ctx.load_texture(
                            "encrypted_login_qr_preview",
                            color_img,
                            egui::TextureOptions::NEAREST,
                        )
                    });
                    self.active_modal = ActiveModal::LoginQr(LoginQrModalState {
                        payload,
                        repo_label,
                        qr_texture,
                        save_status: None,
                    });
                }
                AppEvent::PasswordChanged { re_encrypted } => {
                    self.is_busy = false;
                    self.busy_message.clear();
                    self.active_modal = ActiveModal::None;
                    self.refresh_snapshot();
                    self.show_toast(
                        format!(
                            "Master Password updated! Re-encrypted {re_encrypted} record(s). Push in GitHub Sync to update cloud."
                        ),
                        false,
                    );
                }
                AppEvent::PasswordChangeError(err) => {
                    self.is_busy = false;
                    self.busy_message.clear();
                    if let ActiveModal::ChangeMasterPassword { error, .. } = &mut self.active_modal
                    {
                        *error = Some(err);
                    } else {
                        self.show_toast(err, true);
                    }
                }
                AppEvent::Toast { message, is_error } => {
                    self.is_busy = false;
                    self.busy_message.clear();
                    self.show_toast(message, is_error);
                }
            }
        }
    }

    pub fn open_new_account_modal(&mut self, prefill_password: Option<String>) {
        self.active_modal = ActiveModal::EditAccount(AccountEditorState {
            existing_id: None,
            title: String::new(),
            username: String::new(),
            password: prefill_password.unwrap_or_default(),
            show_password: false,
            url: String::new(),
            notes: String::new(),
            tags_raw: String::new(),
            is_favorite: false,
        });
    }

    pub fn open_edit_item_modal(&mut self, item: &DecryptedVaultItem) {
        match &item.data {
            DecryptedItemData::Account(a) => {
                self.active_modal = ActiveModal::EditAccount(AccountEditorState {
                    existing_id: Some(item.id.clone()),
                    title: a.title.clone(),
                    username: a.username.clone(),
                    password: a.password.clone(),
                    show_password: false,
                    url: a.url.clone(),
                    notes: a.notes.clone(),
                    tags_raw: a.tags.join(", "),
                    is_favorite: a.is_favorite,
                });
            }
            DecryptedItemData::Note(n) => {
                self.active_modal = ActiveModal::EditNote(NoteEditorState {
                    existing_id: Some(item.id.clone()),
                    title: n.title.clone(),
                    content: n.content.clone(),
                    tags_raw: n.tags.join(", "),
                    is_favorite: n.is_favorite,
                });
            }
            DecryptedItemData::File(f) => {
                self.active_modal = ActiveModal::EditFile(FileEditorState {
                    existing_id: Some(item.id.clone()),
                    title: f.title.clone(),
                    file_name: f.file_name.clone(),
                    mime_type: f.mime_type.clone(),
                    selected_path: None,
                    existing_base64: Some(f.base64_content.clone()),
                    file_size_bytes: f.file_size_bytes,
                    notes: f.notes.clone(),
                    tags_raw: f.tags.join(", "),
                    is_favorite: f.is_favorite,
                });
            }
        }
    }

    pub fn open_new_note_modal(&mut self) {
        self.active_modal = ActiveModal::EditNote(NoteEditorState {
            existing_id: None,
            title: String::new(),
            content: String::new(),
            tags_raw: String::new(),
            is_favorite: false,
        });
    }

    pub fn open_new_file_modal(&mut self) {
        self.active_modal = ActiveModal::EditFile(FileEditorState {
            existing_id: None,
            title: String::new(),
            file_name: String::new(),
            mime_type: "application/octet-stream".into(),
            selected_path: None,
            existing_base64: None,
            file_size_bytes: 0,
            notes: String::new(),
            tags_raw: String::new(),
            is_favorite: false,
        });
    }

    pub fn filtered_items(&self) -> Vec<DecryptedVaultItem> {
        let q = self.search_query.trim().to_ascii_lowercase();
        self.items
            .iter()
            .filter(|item| match self.selected_filter {
                VaultFilter::All => true,
                VaultFilter::Accounts => item.category == VaultCategory::Account,
                VaultFilter::Notes => item.category == VaultCategory::Note,
                VaultFilter::Files => item.category == VaultCategory::File,
                VaultFilter::Favorites => item.is_favorite(),
            })
            .filter(|item| {
                if q.is_empty() {
                    return true;
                }
                if item.title().to_ascii_lowercase().contains(&q)
                    || item
                        .tags()
                        .iter()
                        .any(|t| t.to_ascii_lowercase().contains(&q))
                {
                    return true;
                }
                match &item.data {
                    DecryptedItemData::Account(a) => {
                        a.username.to_ascii_lowercase().contains(&q)
                            || a.url.to_ascii_lowercase().contains(&q)
                            || a.notes.to_ascii_lowercase().contains(&q)
                    }
                    DecryptedItemData::Note(n) => n.content.to_ascii_lowercase().contains(&q),
                    DecryptedItemData::File(f) => {
                        f.file_name.to_ascii_lowercase().contains(&q)
                            || f.notes.to_ascii_lowercase().contains(&q)
                    }
                }
            })
            .cloned()
            .collect()
    }
}

impl eframe::App for ObsidianDesktopApp {
    fn update(&mut self, ctx: &egui::Context, _frame: &mut eframe::Frame) {
        self.poll_events(ctx);

        // Keep live countdown ticking smoothly while OAuth Device Flow waits for browser auth
        if matches!(self.device_auth, DeviceAuthState::WaitingForUser { .. }) {
            ctx.request_repaint_after(Duration::from_millis(500));
        }

        // Track user activity & auto-lock idle vault
        let interacted = ctx.input(|i| {
            i.pointer.any_pressed()
                || i.pointer.any_released()
                || !i.events.is_empty()
                || i.raw_scroll_delta != Vec2::ZERO
        });
        if interacted {
            self.last_activity = Instant::now();
        }
        if self.is_unlocked && self.security_settings.auto_lock_minutes > 0 {
            let timeout = Duration::from_secs(self.security_settings.auto_lock_minutes as u64 * 60);
            if self.last_activity.elapsed() >= timeout {
                self.lock_vault_now();
            } else {
                ctx.request_repaint_after(Duration::from_secs(5));
            }
        }

        // Handle Drag & Drop of Login QR PNG files on the onboarding screen
        if !self.is_unlocked && !self.is_initialized {
            let dropped: Option<PathBuf> = ctx.input(|i| {
                i.raw
                    .dropped_files
                    .first()
                    .and_then(|f| f.path.clone())
            });
            if let Some(path) = dropped {
                self.onboarding_tab = OnboardingTab::GitHubOrQr;
                self.action_import_qr_file(path);
            }
        }

        // Expire toast after 4.5s
        if let Some((_, _, shown_at)) = &self.toast {
            if shown_at.elapsed() >= Duration::from_millis(4500) {
                self.toast = None;
            } else {
                ctx.request_repaint_after(Duration::from_millis(250));
            }
        }

        if !self.is_unlocked {
            egui::CentralPanel::default()
                .frame(egui::Frame::none().fill(OBSIDIAN_BG))
                .show(ctx, |ui| {
                    ui::auth::render_auth_screen(self, ctx, ui);
                });
        } else {
            let screen_w = ctx.screen_rect().width();
            let use_rail = screen_w >= 680.0;

            if use_rail {
                egui::SidePanel::left("obsidian_nav_rail")
                    .resizable(false)
                    .exact_width(88.0)
                    .frame(
                        egui::Frame::none()
                            .fill(OBSIDIAN_SURFACE)
                            .stroke(Stroke::new(1.0_f32, OBSIDIAN_OUTLINE))
                            .inner_margin(egui::Margin::symmetric(8.0, 14.0)),
                    )
                    .show(ctx, |ui| {
                        self.render_navigation_rail(ui);
                    });
            } else {
                egui::TopBottomPanel::bottom("obsidian_nav_bar")
                    .resizable(false)
                    .exact_height(68.0)
                    .frame(
                        egui::Frame::none()
                            .fill(OBSIDIAN_SURFACE)
                            .stroke(Stroke::new(1.0_f32, OBSIDIAN_OUTLINE))
                            .inner_margin(egui::Margin::symmetric(8.0, 6.0)),
                    )
                    .show(ctx, |ui| {
                        self.render_navigation_bar(ui);
                    });
            }

            // Main Content Area (centered max 720dp column, matching Android screens)
            egui::CentralPanel::default()
                .frame(
                    egui::Frame::none()
                        .fill(OBSIDIAN_BG)
                        .inner_margin(egui::Margin::symmetric(16.0, 12.0)),
                )
                .show(ctx, |ui| match self.current_tab {
                    MainTab::Vault => ui::dashboard::render_dashboard(self, ctx, ui),
                    MainTab::Generator => ui::generator::render_generator(self, ctx, ui),
                    MainTab::Sync => ui::sync::render_sync_screen(self, ctx, ui),
                    MainTab::Security => ui::security::render_security_screen(self, ctx, ui),
                });

            // Active Modal Windows
            ui::dialogs::render_active_modal(self, ctx);
        }

        // Global Toast / Snackbar Notification Overlay
        if let Some((msg, is_error, _)) = self.toast.clone() {
            let accent = if is_error { DANGER_CRIMSON } else { VAULT_EMERALD };
            egui::Area::new(egui::Id::new("obsidian_toast"))
                .anchor(egui::Align2::CENTER_BOTTOM, Vec2::new(0.0, -24.0))
                .interactable(false)
                .show(ctx, |ui| {
                    egui::Frame::none()
                        .fill(OBSIDIAN_SURFACE_ELEVATED)
                        .stroke(Stroke::new(1.2_f32, accent))
                        .rounding(Rounding::same(14.0))
                        .inner_margin(egui::Margin::symmetric(16.0, 10.0))
                        .show(ui, |ui| {
                            ui.label(egui::RichText::new(msg).color(TEXT_CHALK).size(13.0));
                        });
                });
        }
    }
}

impl ObsidianDesktopApp {
    fn nav_destinations(&self) -> [(MainTab, &'static str, MaterialIcon, Option<usize>); 4] {
        let pending = self.pending_counts.total_pending();
        [
            (MainTab::Vault, "Vault", MaterialIcon::Shield, None),
            (MainTab::Generator, "Generator", MaterialIcon::Password, None),
            (
                MainTab::Sync,
                "Sync",
                MaterialIcon::CloudSync,
                if pending > 0 { Some(pending) } else { None },
            ),
            (MainTab::Security, "Security", MaterialIcon::Security, None),
        ]
    }

    fn render_navigation_rail(&mut self, ui: &mut egui::Ui) {
        ui.vertical_centered(|ui| {
            ui.add_space(4.0);
            for (tab, label, icon, badge) in self.nav_destinations() {
                let selected = self.current_tab == tab;
                if render_m3_nav_item(ui, label, icon, badge, selected, 72.0) {
                    self.current_tab = tab;
                    self.fab_expanded = false;
                }
                ui.add_space(10.0);
            }
        });
    }

    fn render_navigation_bar(&mut self, ui: &mut egui::Ui) {
        let item_w = (ui.available_width() / 4.0).max(64.0);
        ui.horizontal_centered(|ui| {
            ui.spacing_mut().item_spacing.x = 0.0;
            for (tab, label, icon, badge) in self.nav_destinations() {
                let selected = self.current_tab == tab;
                if render_m3_nav_item(ui, label, icon, badge, selected, item_w) {
                    self.current_tab = tab;
                    self.fab_expanded = false;
                }
            }
        });
    }
}

fn render_m3_nav_item(
    ui: &mut egui::Ui,
    label: &str,
    icon: MaterialIcon,
    badge: Option<usize>,
    selected: bool,
    width: f32,
) -> bool {
    let (rect, resp) = ui.allocate_exact_size(Vec2::new(width, 54.0), Sense::click());
    let hovered = resp.hovered();

    // Material 3 indicator capsule behind icon (56×32dp, primaryContainer 60% alpha)
    let pill_rect = Rect::from_center_size(
        Pos2::new(rect.center().x, rect.top() + 18.0),
        Vec2::new(56.0, 30.0),
    );
    if selected {
        ui.painter()
            .rect_filled(pill_rect, Rounding::same(999.0), with_alpha(VAULT_EMERALD_DARK, 180));
    } else if hovered {
        ui.painter()
            .rect_filled(pill_rect, Rounding::same(999.0), OBSIDIAN_SURFACE_ELEVATED);
    }

    let fg = if selected { VAULT_EMERALD } else { TEXT_MUTED };
    let icon_rect = Rect::from_center_size(pill_rect.center(), Vec2::splat(20.0));
    paint_icon_in_rect(ui.painter(), icon, icon_rect, fg);

    // Optional Material 3 numeric badge (amber circle top-right of icon)
    if let Some(count) = badge {
        let badge_text = count.min(99).to_string();
        let badge_center = Pos2::new(icon_rect.right() + 4.0, icon_rect.top() + 1.0);
        ui.painter().circle_filled(badge_center, 8.5, WARNING_AMBER);
        let galley = ui.painter().layout_no_wrap(
            badge_text,
            FontId::monospace(9.5),
            Color32::from_rgb(0x29, 0x12, 0x02),
        );
        ui.painter().galley(
            Pos2::new(
                badge_center.x - galley.size().x * 0.5,
                badge_center.y - galley.size().y * 0.5,
            ),
            galley,
            Color32::from_rgb(0x29, 0x12, 0x02),
        );
    }

    // Label below pill
    let label_galley = ui.painter().layout_no_wrap(
        label.to_string(),
        FontId::proportional(11.5),
        if selected { VAULT_EMERALD } else { TEXT_MUTED },
    );
    ui.painter().galley(
        Pos2::new(
            rect.center().x - label_galley.size().x * 0.5,
            rect.top() + 37.0,
        ),
        label_galley,
        if selected { VAULT_EMERALD } else { TEXT_MUTED },
    );

    resp.clicked()
}

pub fn format_timestamp(epoch_ms: i64) -> String {
    if epoch_ms <= 0 {
        return "Never".to_string();
    }
    chrono::DateTime::from_timestamp_millis(epoch_ms)
        .map(|dt| {
            let local: chrono::DateTime<chrono::Local> = dt.into();
            local.format("%b %d, %H:%M").to_string()
        })
        .unwrap_or_else(|| "Unknown".to_string())
}

pub fn format_file_size(bytes: i64) -> String {
    if bytes < 1024 {
        return format!("{bytes} B");
    }
    let kb = bytes as f64 / 1024.0;
    if kb < 1024.0 {
        return format!("{kb:.1} KB");
    }
    let mb = kb / 1024.0;
    format!("{mb:.2} MB")
}

pub fn parse_tags_csv(raw: &str) -> Vec<String> {
    raw.split(',')
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty())
        .collect()
}
