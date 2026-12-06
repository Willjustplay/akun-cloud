use crate::crypto::{
    create_vault_meta, current_epoch_millis, decode_base64_flexible, decode_salt, decrypt_bytes,
    decrypt_string, derive_key, encode_base64_no_wrap, encrypt_bytes, encrypt_string,
    generate_salt, verify_key_against_meta, EncryptedEnvelope, MasterKey, VaultMeta,
    DEFAULT_ITERATIONS,
};
use crate::github::{
    decode_github_base64_to_string, map_http_error, GitHubClient, ProvisionedGitHubRepo,
    DEFAULT_BRANCH, VAULT_META_PATH,
};
use crate::models::{
    AccountPayload, AppSecuritySettings, ConnectionCheckResult, DecryptedItemData,
    DecryptedVaultItem, FilePayload, GitHubAuthMethod, GitHubRepoConfig, NotePayload,
    PendingSyncCounts, StoredVaultRecord, SyncOperationResult, SyncStatus, VaultCategory,
};
use crate::qr::{
    decrypt_qr_payload, encode_encrypted_qr_payload, parse_envelope, QrLoginSecretPayload,
};
use crate::storage::VaultStorage;
use crate::{VaultError, VaultResult};
use std::collections::{HashMap, HashSet};
use std::path::Path;
use std::thread;
use std::time::Duration;
use uuid::Uuid;

/// High-level ObsidianVault engine orchestrating encrypted local storage, RAM MasterKey,
/// Encrypted Login QR, and GitHub Cloud Sync.
pub struct VaultService {
    storage: VaultStorage,
    github: GitHubClient,
    active_key: Option<MasterKey>,
}

impl VaultService {
    pub fn open_default() -> VaultResult<Self> {
        let storage = VaultStorage::open_default()?;
        Ok(Self {
            storage,
            github: GitHubClient::new(),
            active_key: None,
        })
    }

    pub fn open_in_dir(dir: &Path) -> VaultResult<Self> {
        let storage = VaultStorage::open_in_dir(dir)?;
        Ok(Self {
            storage,
            github: GitHubClient::new(),
            active_key: None,
        })
    }

    pub fn with_github_client(mut self, github: GitHubClient) -> Self {
        self.github = github;
        self
    }

    pub fn github(&self) -> &GitHubClient {
        &self.github
    }

    pub fn data_dir(&self) -> &Path {
        self.storage.data_dir()
    }

    pub fn is_initialized(&self) -> VaultResult<bool> {
        self.storage.is_vault_initialized()
    }

    pub fn is_unlocked(&self) -> bool {
        self.active_key.is_some()
    }

    /// Locks the vault and immediately zeroes the MasterKey bytes in RAM.
    pub fn lock(&mut self) {
        self.active_key = None;
    }

    /// Full Account & Repository Logout: wipes RAM MasterKey, local SQLite cache,
    /// vault metadata, and OS-protected GitHub token.
    pub fn logout_and_reset(&mut self) -> VaultResult<()> {
        self.active_key = None;
        self.storage.clear_all_vault_account_data()
    }

    pub fn get_github_config(&self) -> VaultResult<GitHubRepoConfig> {
        self.storage.get_github_config()
    }

    pub fn get_security_settings(&self) -> VaultResult<AppSecuritySettings> {
        self.storage.get_security_settings()
    }

    pub fn set_auto_lock_minutes(&self, minutes: u32) -> VaultResult<()> {
        self.storage.set_auto_lock_minutes(minutes)
    }

    pub fn save_custom_oauth_client_id(&self, client_id: &str) -> VaultResult<()> {
        self.storage.save_custom_oauth_client_id(client_id)
    }

    // ---- Vault Initialization & Unlock ----

    pub fn create_new_vault(&mut self, master_password: &str) -> VaultResult<()> {
        if master_password.chars().count() < 8 {
            return Err(VaultError::InvalidInput(
                "Master Password must be at least 8 characters.".into(),
            ));
        }
        let salt = generate_salt();
        let master_key = derive_key(master_password, &salt, DEFAULT_ITERATIONS)?;
        let meta = create_vault_meta(&master_key, &salt, DEFAULT_ITERATIONS)?;
        let meta_json = serde_json::to_string(&meta)
            .map_err(|e| VaultError::Crypto(format!("Failed to serialize vault_meta.json: {e}")))?;

        self.storage.clear_all_items()?;
        self.storage.save_vault_meta(&meta_json, None)?;
        self.active_key = Some(master_key);
        Ok(())
    }

    pub fn unlock_with_password(&mut self, master_password: &str) -> VaultResult<()> {
        let meta_json = self
            .storage
            .get_vault_meta_json()?
            .ok_or_else(|| VaultError::NotInitialized("Vault is not initialized.".into()))?;
        let meta: VaultMeta = serde_json::from_str(&meta_json)
            .map_err(|_| VaultError::Storage("Corrupted local vault metadata.".into()))?;
        let salt = decode_salt(&meta)?;
        let derived = derive_key(master_password, &salt, meta.kdf_iterations)?;
        if !verify_key_against_meta(&derived, &meta) {
            return Err(VaultError::AuthFailed(
                "Incorrect Master Password. Decryption failed.".into(),
            ));
        }
        self.active_key = Some(derived);
        Ok(())
    }

    // ---- Decrypted Item Queries & CRUD ----

    pub fn pending_sync_counts(&self) -> VaultResult<PendingSyncCounts> {
        let records = self.storage.get_all_items()?;
        let mut counts = PendingSyncCounts::default();
        for r in records {
            match r.sync_status {
                SyncStatus::PendingPush => counts.to_push += 1,
                SyncStatus::PendingDelete => counts.to_delete += 1,
                SyncStatus::Conflict => counts.conflicts += 1,
                SyncStatus::Synced => {}
            }
        }
        Ok(counts)
    }

    pub fn list_decrypted_items(&self) -> VaultResult<Vec<DecryptedVaultItem>> {
        let key = self
            .active_key
            .as_ref()
            .ok_or_else(|| VaultError::Locked("Vault is locked.".into()))?;
        let records = self.storage.get_all_items()?;
        let mut items = Vec::with_capacity(records.len());
        for record in records {
            if record.sync_status == SyncStatus::PendingDelete {
                continue;
            }
            if let Some(decrypted) = decrypt_record_safely(&record, key) {
                items.push(decrypted);
            }
        }
        Ok(items)
    }

    pub fn save_account(
        &self,
        existing_id: Option<&str>,
        payload: AccountPayload,
    ) -> VaultResult<String> {
        if payload.title.trim().is_empty() {
            return Err(VaultError::InvalidInput("Account title is required.".into()));
        }
        let clean = AccountPayload {
            title: payload.title.trim().to_string(),
            username: payload.username.trim().to_string(),
            password: payload.password,
            url: payload.url.trim().to_string(),
            notes: payload.notes.trim().to_string(),
            tags: clean_tags(payload.tags),
            is_favorite: payload.is_favorite,
        };
        let json = serde_json::to_string(&clean)
            .map_err(|e| VaultError::Crypto(format!("Failed to serialize account: {e}")))?;
        self.save_encrypted_record(existing_id, VaultCategory::Account, &json)
    }

    pub fn save_note(&self, existing_id: Option<&str>, payload: NotePayload) -> VaultResult<String> {
        if payload.title.trim().is_empty() {
            return Err(VaultError::InvalidInput("Note title is required.".into()));
        }
        let clean = NotePayload {
            title: payload.title.trim().to_string(),
            content: payload.content,
            tags: clean_tags(payload.tags),
            is_favorite: payload.is_favorite,
        };
        let json = serde_json::to_string(&clean)
            .map_err(|e| VaultError::Crypto(format!("Failed to serialize note: {e}")))?;
        self.save_encrypted_record(existing_id, VaultCategory::Note, &json)
    }

    pub fn save_file(
        &self,
        existing_id: Option<&str>,
        title: String,
        file_name: String,
        mime_type: String,
        raw_bytes: Option<&[u8]>,
        existing_base64: Option<String>,
        file_size_bytes: i64,
        notes: String,
        tags: Vec<String>,
        is_favorite: bool,
    ) -> VaultResult<String> {
        let (base64_content, size) = match (raw_bytes, existing_base64) {
            (Some(bytes), _) => (encode_base64_no_wrap(bytes), bytes.len() as i64),
            (None, Some(b64)) if !b64.trim().is_empty() => (b64, file_size_bytes),
            _ => {
                return Err(VaultError::InvalidInput(
                    "Select a file to encrypt into the vault.".into(),
                ))
            }
        };

        let clean_title = if title.trim().is_empty() {
            file_name.trim().to_string()
        } else {
            title.trim().to_string()
        };
        let clean_mime = if mime_type.trim().is_empty() {
            "application/octet-stream".to_string()
        } else {
            mime_type.trim().to_string()
        };

        let payload = FilePayload {
            title: clean_title,
            file_name: file_name.trim().to_string(),
            mime_type: clean_mime,
            file_size_bytes: size,
            base64_content,
            notes: notes.trim().to_string(),
            tags: clean_tags(tags),
            is_favorite,
        };
        let json = serde_json::to_string(&payload)
            .map_err(|e| VaultError::Crypto(format!("Failed to serialize file record: {e}")))?;
        self.save_encrypted_record(existing_id, VaultCategory::File, &json)
    }

    pub fn toggle_favorite(&self, item: &DecryptedVaultItem) -> VaultResult<()> {
        match &item.data {
            DecryptedItemData::Account(a) => {
                let mut updated = a.clone();
                updated.is_favorite = !updated.is_favorite;
                self.save_account(Some(&item.id), updated)?;
            }
            DecryptedItemData::Note(n) => {
                let mut updated = n.clone();
                updated.is_favorite = !updated.is_favorite;
                self.save_note(Some(&item.id), updated)?;
            }
            DecryptedItemData::File(f) => {
                self.save_file(
                    Some(&item.id),
                    f.title.clone(),
                    f.file_name.clone(),
                    f.mime_type.clone(),
                    None,
                    Some(f.base64_content.clone()),
                    f.file_size_bytes,
                    f.notes.clone(),
                    f.tags.clone(),
                    !f.is_favorite,
                )?;
            }
        }
        Ok(())
    }

    pub fn delete_item(&self, id: &str) -> VaultResult<()> {
        let Some(mut existing) = self.storage.get_item_by_id(id)? else {
            return Ok(());
        };
        if existing
            .remote_sha
            .as_deref()
            .map(str::trim)
            .unwrap_or("")
            .is_empty()
        {
            self.storage.hard_delete_item(id)
        } else {
            existing.sync_status = SyncStatus::PendingDelete;
            existing.updated_at = current_epoch_millis();
            self.storage.upsert_item(&existing)
        }
    }

    pub fn decode_file_bytes(file: &FilePayload) -> VaultResult<Vec<u8>> {
        decode_base64_flexible(&file.base64_content)
    }

    // ---- Master Password Rotation ----

    pub fn change_master_password(
        &mut self,
        current_password: &str,
        new_password: &str,
    ) -> VaultResult<usize> {
        if new_password.chars().count() < 8 {
            return Err(VaultError::InvalidInput(
                "New Master Password must be at least 8 characters.".into(),
            ));
        }
        let meta_json = self
            .storage
            .get_vault_meta_json()?
            .ok_or_else(|| VaultError::NotInitialized("Vault metadata missing.".into()))?;
        let old_meta: VaultMeta = serde_json::from_str(&meta_json)
            .map_err(|_| VaultError::Storage("Corrupted vault metadata.".into()))?;

        let old_salt = decode_salt(&old_meta)?;
        let old_key = derive_key(current_password, &old_salt, old_meta.kdf_iterations)?;
        if !verify_key_against_meta(&old_key, &old_meta) {
            return Err(VaultError::AuthFailed(
                "Current Master Password is incorrect.".into(),
            ));
        }

        let new_salt = generate_salt();
        let new_key = derive_key(new_password, &new_salt, DEFAULT_ITERATIONS)?;
        let new_meta = create_vault_meta(&new_key, &new_salt, DEFAULT_ITERATIONS)?;
        let new_meta_json = serde_json::to_string(&new_meta)
            .map_err(|e| VaultError::Crypto(format!("Failed to serialize new metadata: {e}")))?;

        let all_records = self.storage.get_all_items()?;
        let mut re_encrypted = Vec::with_capacity(all_records.len());
        let mut count = 0usize;

        for mut record in all_records {
            if record.sync_status == SyncStatus::PendingDelete {
                re_encrypted.push(record);
                continue;
            }
            let old_env: EncryptedEnvelope = serde_json::from_str(&record.encrypted_payload)
                .map_err(|_| {
                    VaultError::Storage(format!("Failed to read envelope for {}", record.id))
                })?;
            let plaintext = decrypt_bytes(&old_env, &old_key)?;
            let new_env = encrypt_bytes(&plaintext, &new_key)?;
            record.encrypted_payload = serde_json::to_string(&new_env)
                .map_err(|e| VaultError::Crypto(format!("Envelope serialize failed: {e}")))?;
            record.sync_status = SyncStatus::PendingPush;
            record.updated_at = current_epoch_millis();
            record.conflict_remote_payload = None;
            record.conflict_remote_sha = None;
            re_encrypted.push(record);
            count += 1;
        }

        self.storage.upsert_all_items(&re_encrypted)?;
        let meta_sha = self.storage.get_vault_meta_sha()?;
        self.storage
            .save_vault_meta(&new_meta_json, meta_sha.as_deref())?;
        self.active_key = Some(new_key);
        Ok(count)
    }

    // ---- Encrypted Login QR ----

    pub fn generate_encrypted_login_qr_payload(&self) -> VaultResult<String> {
        let key = self
            .active_key
            .as_ref()
            .ok_or_else(|| VaultError::Locked("Unlock the vault before generating a Login QR.".into()))?;
        let config = self.require_configured_repo()?;
        let token = self
            .storage
            .get_decrypted_github_token()?
            .ok_or_else(|| {
                VaultError::AuthFailed(
                    "GitHub token is missing. Reconnect GitHub in Sync settings.".into(),
                )
            })?;
        let meta_json = self
            .storage
            .get_vault_meta_json()?
            .ok_or_else(|| VaultError::NotInitialized("Vault metadata missing.".into()))?;
        let meta: VaultMeta = serde_json::from_str(&meta_json)
            .map_err(|_| VaultError::Storage("Corrupted local vault metadata.".into()))?;

        let secret = QrLoginSecretPayload {
            owner: config.owner,
            repo: config.repo,
            branch: config.branch,
            token,
            auth_method: config
                .auth_method
                .unwrap_or(GitHubAuthMethod::OauthAuto)
                .as_str()
                .to_string(),
            oauth_client_id: if config.custom_oauth_client_id.trim().is_empty() {
                None
            } else {
                Some(config.custom_oauth_client_id.trim().to_string())
            },
        };
        encode_encrypted_qr_payload(&secret, &meta, key)
    }

    pub fn restore_from_encrypted_login_qr<F>(
        &mut self,
        raw_qr_text: &str,
        master_password: &str,
        mut on_progress: F,
    ) -> VaultResult<SyncOperationResult>
    where
        F: FnMut(String),
    {
        on_progress("Decrypting Login QR with Master Password…".into());
        let envelope = parse_envelope(raw_qr_text)?;
        let (payload, qr_derived_key) = decrypt_qr_payload(&envelope, master_password)?;

        let clean_owner = payload.owner.trim();
        let clean_repo = payload.repo.trim();
        let clean_branch = if payload.branch.trim().is_empty() {
            DEFAULT_BRANCH
        } else {
            payload.branch.trim()
        };
        let clean_token = payload.token.trim();
        let auth_method = GitHubAuthMethod::from_str_lossy(&payload.auth_method);

        on_progress(format!("Connecting to @{clean_owner}/{clean_repo}…"));
        let meta_resp = self
            .github
            .get_file_content(
                clean_token,
                clean_owner,
                clean_repo,
                VAULT_META_PATH,
                clean_branch,
            )
            .map_err(|(code, msg)| match code {
                401 => VaultError::AuthFailed(
                    "The GitHub token inside this Login QR has expired or was revoked. Sign in with GitHub instead."
                        .into(),
                ),
                404 => VaultError::Network(format!(
                    "Connected to @{clean_owner}/{clean_repo}, but no 'vault_meta.json' exists on branch '{clean_branch}'. Push from your original device first."
                )),
                _ => map_http_error(code, msg, "Fetch vault_meta.json"),
            })?;

        let meta_json =
            decode_github_base64_to_string(meta_resp.content.as_deref().unwrap_or(""))?;
        let remote_meta: VaultMeta = serde_json::from_str(&meta_json)
            .map_err(|_| VaultError::Network("Invalid remote vault_meta.json format.".into()))?;

        let active_key = if verify_key_against_meta(&qr_derived_key, &remote_meta) {
            qr_derived_key
        } else if remote_meta.salt_base64 != envelope.s {
            let remote_salt = decode_salt(&remote_meta)?;
            let re_derived = derive_key(master_password, &remote_salt, remote_meta.kdf_iterations)?;
            if verify_key_against_meta(&re_derived, &remote_meta) {
                re_derived
            } else {
                return Err(VaultError::AuthFailed(
                    "Master Password on GitHub was changed after this QR was created. Generate a fresh Login QR from your active device."
                        .into(),
                ));
            }
        } else {
            return Err(VaultError::AuthFailed(
                "This Login QR does not match the current vault key on GitHub. Generate a fresh Login QR from your active device."
                    .into(),
            ));
        };

        self.storage.clear_all_items()?;
        self.storage
            .save_vault_meta(&meta_json, meta_resp.sha.as_deref())?;
        self.storage.save_github_config(
            clean_owner,
            clean_repo,
            clean_branch,
            clean_token,
            auth_method,
        )?;
        if let Some(cid) = payload.oauth_client_id.as_deref().filter(|s| !s.trim().is_empty()) {
            self.storage.save_custom_oauth_client_id(cid)?;
        }
        self.active_key = Some(active_key);
        self.pull_from_github(on_progress)
    }

    // ---- OAuth & Manual GitHub Restore / Connect ----

    pub fn complete_oauth_restore<F>(
        &mut self,
        provisioned: &ProvisionedGitHubRepo,
        master_password: &str,
        mut on_progress: F,
    ) -> VaultResult<SyncOperationResult>
    where
        F: FnMut(String),
    {
        if master_password.trim().is_empty() {
            return Err(VaultError::InvalidInput(
                "Enter your Master Password to decrypt your cloud vault.".into(),
            ));
        }

        on_progress(format!(
            "Verifying vault metadata in @{}/{}…",
            provisioned.owner, provisioned.repo
        ));
        let (meta_json, meta_sha) = if let Some(ref existing) = provisioned.remote_meta_json {
            (existing.clone(), provisioned.remote_meta_sha.clone())
        } else {
            let resp = self
                .github
                .get_file_content(
                    &provisioned.access_token,
                    &provisioned.owner,
                    &provisioned.repo,
                    VAULT_META_PATH,
                    &provisioned.branch,
                )
                .map_err(|(code, msg)| map_http_error(code, msg, "Fetch vault_meta.json"))?;
            (
                decode_github_base64_to_string(resp.content.as_deref().unwrap_or(""))?,
                resp.sha,
            )
        };

        let meta: VaultMeta = serde_json::from_str(&meta_json)
            .map_err(|_| VaultError::Network("Invalid vault_meta.json format.".into()))?;
        let salt = decode_salt(&meta)?;
        let derived = derive_key(master_password, &salt, meta.kdf_iterations)?;
        if !verify_key_against_meta(&derived, &meta) {
            return Err(VaultError::AuthFailed(format!(
                "Incorrect Master Password for @{}/{}.",
                provisioned.owner, provisioned.repo
            )));
        }

        self.storage.clear_all_items()?;
        self.storage.save_vault_meta(&meta_json, meta_sha.as_deref())?;
        self.storage.save_github_config(
            &provisioned.owner,
            &provisioned.repo,
            &provisioned.branch,
            &provisioned.access_token,
            GitHubAuthMethod::OauthAuto,
        )?;
        self.active_key = Some(derived);
        self.pull_from_github(on_progress)
    }

    pub fn complete_oauth_new_vault<F>(
        &mut self,
        provisioned: &ProvisionedGitHubRepo,
        master_password: &str,
        mut on_progress: F,
    ) -> VaultResult<String>
    where
        F: FnMut(String),
    {
        on_progress("Deriving AES-256-GCM Master Key…".into());
        self.create_new_vault(master_password)?;
        self.storage.save_github_config(
            &provisioned.owner,
            &provisioned.repo,
            &provisioned.branch,
            &provisioned.access_token,
            GitHubAuthMethod::OauthAuto,
        )?;

        let mut push_res = self.push_to_github(&mut on_progress);
        if push_res.is_err() && provisioned.repo_created_now {
            thread::sleep(Duration::from_millis(900));
            push_res = self.push_to_github(&mut on_progress);
        }

        if push_res.is_ok() {
            Ok(format!(
                "Vault created & synced to @{}/{}.",
                provisioned.owner, provisioned.repo
            ))
        } else {
            Ok(format!(
                "Vault created & connected to @{}/{}. Click Push in GitHub Sync to finish initial upload.",
                provisioned.owner, provisioned.repo
            ))
        }
    }

    pub fn connect_oauth_to_active_vault(
        &self,
        provisioned: &ProvisionedGitHubRepo,
    ) -> VaultResult<()> {
        self.storage.save_github_config(
            &provisioned.owner,
            &provisioned.repo,
            &provisioned.branch,
            &provisioned.access_token,
            GitHubAuthMethod::OauthAuto,
        )
    }

    pub fn restore_from_github<F>(
        &mut self,
        owner: &str,
        repo: &str,
        branch: &str,
        pat: &str,
        master_password: &str,
        mut on_progress: F,
    ) -> VaultResult<SyncOperationResult>
    where
        F: FnMut(String),
    {
        let clean_owner = owner.trim();
        let clean_repo = repo.trim();
        let clean_branch = if branch.trim().is_empty() {
            DEFAULT_BRANCH
        } else {
            branch.trim()
        };
        let clean_pat = pat.trim();

        if clean_owner.is_empty() || clean_repo.is_empty() || clean_pat.is_empty() {
            return Err(VaultError::InvalidInput(
                "Fill in GitHub owner, repository, and Personal Access Token.".into(),
            ));
        }
        if master_password.trim().is_empty() {
            return Err(VaultError::InvalidInput(
                "Enter your Master Password to decrypt the remote vault.".into(),
            ));
        }

        on_progress(format!("Fetching vault_meta.json from {clean_owner}/{clean_repo}…"));
        let meta_resp = self
            .github
            .get_file_content(
                clean_pat,
                clean_owner,
                clean_repo,
                VAULT_META_PATH,
                clean_branch,
            )
            .map_err(|(code, msg)| {
                if code == 404 {
                    VaultError::Network(format!(
                        "No 'vault_meta.json' found in {clean_owner}/{clean_repo} ({clean_branch}). Create a new vault instead."
                    ))
                } else {
                    map_http_error(code, msg, "Fetch vault_meta.json")
                }
            })?;

        let meta_json =
            decode_github_base64_to_string(meta_resp.content.as_deref().unwrap_or(""))?;
        let meta: VaultMeta = serde_json::from_str(&meta_json)
            .map_err(|_| VaultError::Network("Invalid vault_meta.json format.".into()))?;
        let salt = decode_salt(&meta)?;
        let derived = derive_key(master_password, &salt, meta.kdf_iterations)?;
        if !verify_key_against_meta(&derived, &meta) {
            return Err(VaultError::AuthFailed(
                "Incorrect Master Password for this GitHub vault.".into(),
            ));
        }

        self.storage.clear_all_items()?;
        self.storage
            .save_vault_meta(&meta_json, meta_resp.sha.as_deref())?;
        self.storage.save_github_config(
            clean_owner,
            clean_repo,
            clean_branch,
            clean_pat,
            GitHubAuthMethod::ManualPat,
        )?;
        self.active_key = Some(derived);
        self.pull_from_github(on_progress)
    }

    pub fn test_github_connection(
        &self,
        owner: &str,
        repo: &str,
        branch: &str,
        pat: &str,
    ) -> VaultResult<ConnectionCheckResult> {
        let effective_pat = if pat.trim().is_empty() {
            self.storage.get_decrypted_github_token()?.unwrap_or_default()
        } else {
            pat.trim().to_string()
        };
        self.github
            .test_connection(owner, repo, branch, &effective_pat)
    }

    pub fn save_manual_github_config(
        &self,
        owner: &str,
        repo: &str,
        branch: &str,
        pat: &str,
    ) -> VaultResult<()> {
        let clean_owner = owner.trim();
        let clean_repo = repo.trim();
        let clean_branch = if branch.trim().is_empty() {
            DEFAULT_BRANCH
        } else {
            branch.trim()
        };
        let effective_pat = if pat.trim().is_empty() {
            self.storage.get_decrypted_github_token()?.unwrap_or_default()
        } else {
            pat.trim().to_string()
        };

        if clean_owner.is_empty() || clean_repo.is_empty() || effective_pat.is_empty() {
            return Err(VaultError::InvalidInput(
                "Owner, Repository Name, and Personal Access Token are required.".into(),
            ));
        }
        self.storage.save_github_config(
            clean_owner,
            clean_repo,
            clean_branch,
            &effective_pat,
            GitHubAuthMethod::ManualPat,
        )
    }

    // ---- Pull / Push / Conflict Resolution (100% compatible with Android GitHubSyncRepository) ----

    pub fn pull_from_github<F>(&self, mut on_progress: F) -> VaultResult<SyncOperationResult>
    where
        F: FnMut(String),
    {
        let config = self.require_configured_repo()?;
        let pat = self
            .storage
            .get_decrypted_github_token()?
            .ok_or_else(|| {
                VaultError::AuthFailed(
                    "GitHub token missing. Reconnect GitHub in Sync settings.".into(),
                )
            })?;
        let master_key = self
            .active_key
            .as_ref()
            .ok_or_else(|| VaultError::Locked("Vault must be unlocked before pulling.".into()))?;

        on_progress(format!("Checking branch '{}'…", config.branch));
        let branch_resp = match self
            .github
            .get_branch(&pat, &config.owner, &config.repo, &config.branch)
        {
            Ok(b) => b,
            Err((404, _)) | Err((409, _)) => {
                return Ok(SyncOperationResult {
                    summary: format!(
                        "Remote repository branch '{}' is empty. Use Push to initialize folders.",
                        config.branch
                    ),
                    pulled_or_pushed_count: 0,
                    deleted_count: 0,
                    conflict_count: 0,
                    notes: Vec::new(),
                });
            }
            Err((code, msg)) => return Err(map_http_error(code, msg, "Fetch branch")),
        };

        let tree_sha = branch_resp.commit.commit.tree.sha;
        on_progress("Listing encrypted folders (accounts/, notes/, files/)…".into());
        let tree_resp = self
            .github
            .get_recursive_tree(&pat, &config.owner, &config.repo, &tree_sha)
            .map_err(|(code, msg)| map_http_error(code, msg, "Fetch repository tree"))?;

        let blob_entries: Vec<_> = tree_resp
            .tree
            .into_iter()
            .filter(|e| e.entry_type == "blob")
            .collect();

        // Check vault_meta.json compatibility
        if let Some(meta_entry) = blob_entries.iter().find(|e| e.path == VAULT_META_PATH) {
            let local_sha = self.storage.get_vault_meta_sha()?;
            if local_sha.as_deref() != Some(meta_entry.sha.as_str()) {
                if let Ok(blob) =
                    self.github
                        .get_git_blob(&pat, &config.owner, &config.repo, &meta_entry.sha)
                {
                    if let Ok(remote_meta_json) =
                        decode_github_base64_to_string(blob.content.as_deref().unwrap_or(""))
                    {
                        if let Ok(remote_meta) = serde_json::from_str::<VaultMeta>(&remote_meta_json)
                        {
                            if !verify_key_against_meta(master_key, &remote_meta) {
                                return Err(VaultError::AuthFailed(
                                    "Remote vault_meta.json uses a different Master Password. Re-sync or restore with matching Master Password."
                                        .into(),
                                ));
                            }
                            self.storage
                                .save_vault_meta(&remote_meta_json, Some(&meta_entry.sha))?;
                        }
                    }
                }
            }
        }

        // Filter encrypted vault blobs under accounts/, notes/, files/
        let remote_vault_blobs: Vec<(String, VaultCategory, String, String)> = blob_entries
            .into_iter()
            .filter_map(|entry| {
                let mut parts = entry.path.split('/');
                let folder = parts.next()?;
                let filename = parts.next()?;
                if parts.next().is_some() {
                    return None;
                }
                let id = filename.strip_suffix(".enc")?;
                if !is_valid_item_id(id) {
                    return None;
                }
                let category = VaultCategory::from_folder(folder)?;
                Some((id.to_string(), category, entry.path, entry.sha))
            })
            .collect();

        let local_map: HashMap<String, StoredVaultRecord> = self
            .storage
            .get_all_items()?
            .into_iter()
            .map(|r| (r.id.clone(), r))
            .collect();

        let mut remote_paths_seen = HashSet::new();
        let mut pulled_count = 0usize;
        let mut conflict_count = 0usize;
        let mut deleted_count = 0usize;
        let mut notes = Vec::new();
        let total = remote_vault_blobs.len();

        for (idx, (id, category, path, sha)) in remote_vault_blobs.into_iter().enumerate() {
            remote_paths_seen.insert(path.clone());
            let existing = local_map.get(&id);

            if let Some(ex) = existing {
                if ex.remote_sha.as_deref() == Some(sha.as_str())
                    && ex.sync_status == SyncStatus::Synced
                {
                    continue;
                }
            }

            on_progress(format!("Downloading {path} ({}/{total})…", idx + 1));
            let blob = match self
                .github
                .get_git_blob(&pat, &config.owner, &config.repo, &sha)
            {
                Ok(b) => b,
                Err((code, _)) => {
                    notes.push(format!("Skipped {path}: HTTP {code}"));
                    continue;
                }
            };
            let envelope_json =
                match decode_github_base64_to_string(blob.content.as_deref().unwrap_or("")) {
                    Ok(s) => s,
                    Err(_) => {
                        notes.push(format!("Skipped malformed file {path}"));
                        continue;
                    }
                };
            if serde_json::from_str::<EncryptedEnvelope>(&envelope_json).is_err() {
                notes.push(format!("Skipped malformed file {path}"));
                continue;
            }

            match existing {
                None => {
                    self.storage.upsert_item(&StoredVaultRecord {
                        id,
                        category,
                        encrypted_payload: envelope_json,
                        remote_path: path,
                        remote_sha: Some(sha),
                        sync_status: SyncStatus::Synced,
                        updated_at: current_epoch_millis(),
                        conflict_remote_payload: None,
                        conflict_remote_sha: None,
                    })?;
                    pulled_count += 1;
                }
                Some(ex) => {
                    if ex.sync_status == SyncStatus::Synced {
                        let mut updated = ex.clone();
                        updated.encrypted_payload = envelope_json;
                        updated.remote_sha = Some(sha);
                        updated.sync_status = SyncStatus::Synced;
                        updated.updated_at = current_epoch_millis();
                        updated.conflict_remote_payload = None;
                        updated.conflict_remote_sha = None;
                        self.storage.upsert_item(&updated)?;
                        pulled_count += 1;
                    } else if ex.remote_sha.as_deref() != Some(sha.as_str()) {
                        let mut conflicted = ex.clone();
                        conflicted.sync_status = SyncStatus::Conflict;
                        conflicted.conflict_remote_payload = Some(envelope_json);
                        conflicted.conflict_remote_sha = Some(sha);
                        self.storage.upsert_item(&conflicted)?;
                        conflict_count += 1;
                        notes.push(format!("Conflict detected on {path}"));
                    }
                }
            }
        }

        // Delete locally synced records removed remotely
        for local in local_map.values() {
            if local.sync_status == SyncStatus::Synced
                && !remote_paths_seen.contains(&local.remote_path)
            {
                self.storage.hard_delete_item(&local.id)?;
                deleted_count += 1;
            }
        }

        let mut summary = format!("Pulled {pulled_count} updated");
        if deleted_count > 0 {
            summary.push_str(&format!(", removed {deleted_count} deleted"));
        }
        if conflict_count > 0 {
            summary.push_str(&format!(", {conflict_count} conflict(s)"));
        }
        self.storage
            .update_last_sync(current_epoch_millis(), &summary)?;

        Ok(SyncOperationResult {
            summary,
            pulled_or_pushed_count: pulled_count,
            deleted_count,
            conflict_count,
            notes,
        })
    }

    pub fn push_to_github<F>(&self, mut on_progress: F) -> VaultResult<SyncOperationResult>
    where
        F: FnMut(String),
    {
        let config = self.require_configured_repo()?;
        let pat = self
            .storage
            .get_decrypted_github_token()?
            .ok_or_else(|| {
                VaultError::AuthFailed(
                    "GitHub token missing. Reconnect GitHub in Sync settings.".into(),
                )
            })?;

        let local_meta_json = self
            .storage
            .get_vault_meta_json()?
            .ok_or_else(|| VaultError::NotInitialized("Local vault_meta.json missing.".into()))?;

        on_progress("Verifying vault_meta.json on GitHub…".into());
        let mut remote_meta_sha = self.storage.get_vault_meta_sha()?;
        if let Ok(existing_meta) = self.github.get_file_content(
            &pat,
            &config.owner,
            &config.repo,
            VAULT_META_PATH,
            &config.branch,
        ) {
            remote_meta_sha = existing_meta.sha;
        }

        let meta_put = self
            .github
            .put_file_content(
                &pat,
                &config.owner,
                &config.repo,
                VAULT_META_PATH,
                &config.branch,
                "vault(meta): update AES-256 KDF metadata",
                &local_meta_json,
                remote_meta_sha.as_deref(),
            )
            .map_err(|(code, msg)| map_http_error(code, msg, "Push vault_meta.json"))?;

        if let Some(new_sha) = meta_put.content.and_then(|c| c.sha) {
            self.storage.save_vault_meta_sha(&new_sha)?;
        }

        let records = self.storage.get_all_items()?;
        let pending_push: Vec<_> = records
            .iter()
            .filter(|r| r.sync_status == SyncStatus::PendingPush)
            .cloned()
            .collect();
        let pending_delete: Vec<_> = records
            .iter()
            .filter(|r| r.sync_status == SyncStatus::PendingDelete)
            .cloned()
            .collect();
        let existing_conflicts = records
            .iter()
            .filter(|r| r.sync_status == SyncStatus::Conflict)
            .count();

        let mut pushed_count = 0usize;
        let mut deleted_count = 0usize;
        let mut new_conflicts = 0usize;
        let mut notes = Vec::new();

        for (idx, mut record) in pending_push.into_iter().enumerate() {
            on_progress(format!("Pushing {} ({})…", record.remote_path, idx + 1));
            let short_id: String = record.id.chars().take(8).collect();
            let msg = format!(
                "vault({}): sync encrypted item {short_id}",
                record.category.folder_name()
            );
            match self.github.put_file_content(
                &pat,
                &config.owner,
                &config.repo,
                &record.remote_path,
                &config.branch,
                &msg,
                &record.encrypted_payload,
                record.remote_sha.as_deref(),
            ) {
                Ok(resp) => {
                    if let Some(sha) = resp.content.and_then(|c| c.sha) {
                        record.remote_sha = Some(sha);
                    }
                    record.sync_status = SyncStatus::Synced;
                    record.conflict_remote_payload = None;
                    record.conflict_remote_sha = None;
                    self.storage.upsert_item(&record)?;
                    pushed_count += 1;
                }
                Err((409, _)) | Err((422, _)) => {
                    record.sync_status = SyncStatus::Conflict;
                    self.storage.upsert_item(&record)?;
                    new_conflicts += 1;
                    notes.push(format!(
                        "SHA mismatch on {} — Pull to resolve conflict.",
                        record.remote_path
                    ));
                }
                Err((code, err_msg)) => {
                    return Err(map_http_error(
                        code,
                        err_msg,
                        &format!("Push {}", record.remote_path),
                    ));
                }
            }
        }

        for (idx, mut record) in pending_delete.into_iter().enumerate() {
            let Some(sha) = record.remote_sha.clone().filter(|s| !s.trim().is_empty()) else {
                self.storage.hard_delete_item(&record.id)?;
                deleted_count += 1;
                continue;
            };
            on_progress(format!("Deleting {} ({})…", record.remote_path, idx + 1));
            let short_id: String = record.id.chars().take(8).collect();
            let msg = format!(
                "vault({}): delete item {short_id}",
                record.category.folder_name()
            );
            match self.github.delete_file_content(
                &pat,
                &config.owner,
                &config.repo,
                &record.remote_path,
                &config.branch,
                &msg,
                &sha,
            ) {
                Ok(()) | Err((404, _)) => {
                    self.storage.hard_delete_item(&record.id)?;
                    deleted_count += 1;
                }
                Err((409, _)) => {
                    record.sync_status = SyncStatus::Conflict;
                    self.storage.upsert_item(&record)?;
                    new_conflicts += 1;
                    notes.push(format!(
                        "Delete conflict on {} — Pull first.",
                        record.remote_path
                    ));
                }
                Err((code, err_msg)) => {
                    return Err(map_http_error(
                        code,
                        err_msg,
                        &format!("Delete {}", record.remote_path),
                    ));
                }
            }
        }

        let total_conflicts = existing_conflicts + new_conflicts;
        let mut summary = format!("Pushed {pushed_count} encrypted");
        if deleted_count > 0 {
            summary.push_str(&format!(", deleted {deleted_count} remote"));
        }
        if total_conflicts > 0 {
            summary.push_str(&format!(", {total_conflicts} conflict(s)"));
        }
        self.storage
            .update_last_sync(current_epoch_millis(), &summary)?;

        Ok(SyncOperationResult {
            summary,
            pulled_or_pushed_count: pushed_count,
            deleted_count,
            conflict_count: total_conflicts,
            notes,
        })
    }

    pub fn resolve_conflict(&self, item_id: &str, keep_local: bool) -> VaultResult<()> {
        let mut record = self
            .storage
            .get_item_by_id(item_id)?
            .ok_or_else(|| VaultError::Storage("Conflict item not found.".into()))?;
        if keep_local {
            if let Some(sha) = record.conflict_remote_sha.take() {
                record.remote_sha = Some(sha);
            }
            record.sync_status = SyncStatus::PendingPush;
            record.conflict_remote_payload = None;
            record.updated_at = current_epoch_millis();
            self.storage.upsert_item(&record)
        } else {
            let remote_payload = record.conflict_remote_payload.take().ok_or_else(|| {
                VaultError::Storage("Remote payload missing. Pull from GitHub first.".into())
            })?;
            record.encrypted_payload = remote_payload;
            if let Some(sha) = record.conflict_remote_sha.take() {
                record.remote_sha = Some(sha);
            }
            record.sync_status = SyncStatus::Synced;
            record.updated_at = current_epoch_millis();
            self.storage.upsert_item(&record)
        }
    }

    // ---- Internal Helpers ----

    fn require_configured_repo(&self) -> VaultResult<GitHubRepoConfig> {
        let config = self.storage.get_github_config()?;
        if !config.is_configured() {
            return Err(VaultError::InvalidInput(
                "Connect your GitHub repository before syncing.".into(),
            ));
        }
        Ok(config)
    }

    fn save_encrypted_record(
        &self,
        existing_id: Option<&str>,
        category: VaultCategory,
        plaintext_json: &str,
    ) -> VaultResult<String> {
        let key = self
            .active_key
            .as_ref()
            .ok_or_else(|| VaultError::Locked("Vault is locked.".into()))?;
        let id = existing_id
            .map(str::to_string)
            .unwrap_or_else(|| Uuid::new_v4().to_string());
        let existing = existing_id
            .map(|eid| self.storage.get_item_by_id(eid))
            .transpose()?
            .flatten();

        let envelope = encrypt_string(plaintext_json, key)?;
        let envelope_json = serde_json::to_string(&envelope)
            .map_err(|e| VaultError::Crypto(format!("Failed to serialize envelope: {e}")))?;
        let remote_path = existing
            .as_ref()
            .map(|e| e.remote_path.clone())
            .unwrap_or_else(|| format!("{}/{}.enc", category.folder_name(), id));

        let record = StoredVaultRecord {
            id: id.clone(),
            category,
            encrypted_payload: envelope_json,
            remote_path,
            remote_sha: existing.as_ref().and_then(|e| e.remote_sha.clone()),
            sync_status: SyncStatus::PendingPush,
            updated_at: current_epoch_millis(),
            conflict_remote_payload: existing
                .as_ref()
                .and_then(|e| e.conflict_remote_payload.clone()),
            conflict_remote_sha: existing
                .as_ref()
                .and_then(|e| e.conflict_remote_sha.clone()),
        };
        self.storage.upsert_item(&record)?;
        Ok(id)
    }
}

fn decrypt_record_safely(
    record: &StoredVaultRecord,
    key: &MasterKey,
) -> Option<DecryptedVaultItem> {
    let envelope: EncryptedEnvelope = serde_json::from_str(&record.encrypted_payload).ok()?;
    let json = decrypt_string(&envelope, key).ok()?;
    let data = match record.category {
        VaultCategory::Account => {
            DecryptedItemData::Account(serde_json::from_str::<AccountPayload>(&json).ok()?)
        }
        VaultCategory::Note => {
            DecryptedItemData::Note(serde_json::from_str::<NotePayload>(&json).ok()?)
        }
        VaultCategory::File => {
            DecryptedItemData::File(serde_json::from_str::<FilePayload>(&json).ok()?)
        }
    };
    Some(DecryptedVaultItem {
        id: record.id.clone(),
        category: record.category,
        data,
        remote_path: record.remote_path.clone(),
        remote_sha: record.remote_sha.clone(),
        sync_status: record.sync_status,
        updated_at: record.updated_at,
    })
}

fn clean_tags(tags: Vec<String>) -> Vec<String> {
    tags.into_iter()
        .map(|t| t.trim().to_string())
        .filter(|t| !t.is_empty())
        .collect()
}

fn is_valid_item_id(id: &str) -> bool {
    !id.is_empty()
        && id.len() <= 128
        && id
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'_' || b == b'-')
}
