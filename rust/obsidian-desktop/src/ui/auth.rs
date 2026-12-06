use crate::app::{DeviceAuthState, ObsidianDesktopApp, OnboardingTab};
use crate::theme::{
    card_frame, elevated_card_frame, primary_button, secondary_button, status_pill, DANGER_CRIMSON,
    NOTE_VIOLET, OBSIDIAN_SURFACE_ELEVATED, SYNC_CYAN, TEXT_CHALK, TEXT_MUTED, TEXT_SUBTLE,
    VAULT_EMERALD, WARNING_AMBER,
};
use eframe::egui::{self, Vec2};
use obsidian_core::crypto::{current_epoch_millis, evaluate_password_strength, StrengthLevel};

pub fn render_auth_screen(
    app: &mut ObsidianDesktopApp,
    ctx: &egui::Context,
    ui: &mut egui::Ui,
) {
    egui::ScrollArea::vertical()
        .auto_shrink([false, false])
        .show(ui, |ui| {
            ui.vertical_centered(|ui| {
                ui.add_space(28.0);

                if let Some(tex) = &app.logo_texture {
                    ui.add(egui::Image::new(tex).fit_to_exact_size(Vec2::splat(96.0)));
                }
                ui.add_space(10.0);
                ui.label(
                    egui::RichText::new("ObsidianVault")
                        .size(28.0)
                        .strong()
                        .color(TEXT_CHALK),
                );
                ui.add_space(6.0);
                status_pill(
                    ui,
                    "AES-256-GCM · PBKDF2-SHA256 · RUST CORE · GITHUB SYNC",
                    VAULT_EMERALD,
                );
                ui.add_space(22.0);

                let card_width = ui.available_width().min(540.0);
                ui.allocate_ui_with_layout(
                    Vec2::new(card_width, 0.0),
                    egui::Layout::top_down(egui::Align::LEFT),
                    |ui| {
                        if app.is_initialized {
                            render_unlock_card(app, ctx, ui);
                        } else {
                            render_onboarding_card(app, ctx, ui);
                        }
                    },
                );

                ui.add_space(28.0);
            });
        });
}

fn render_unlock_card(app: &mut ObsidianDesktopApp, ctx: &egui::Context, ui: &mut egui::Ui) {
    card_frame().show(ui, |ui| {
        ui.set_min_width(ui.available_width());
        ui.label(
            egui::RichText::new("Unlock Your Vault")
                .size(20.0)
                .strong()
                .color(TEXT_CHALK),
        );
        ui.label(
            egui::RichText::new(
                "Enter your Master Password to derive the AES-256-GCM decryption key locally in zeroizing RAM.",
            )
            .size(13.0)
            .color(TEXT_MUTED),
        );

        if app.github_config.is_configured() {
            ui.add_space(8.0);
            status_pill(ui, &app.github_config.repo_label(), SYNC_CYAN);
        }

        ui.add_space(16.0);
        ui.label(egui::RichText::new("Master Password").size(12.5).color(TEXT_MUTED));
        ui.horizontal(|ui| {
            let resp = ui.add_sized(
                Vec2::new(ui.available_width() - 68.0, 34.0),
                egui::TextEdit::singleline(&mut app.unlock_password)
                    .password(!app.show_unlock_password)
                    .hint_text("Enter Master Password…"),
            );
            if resp.lost_focus() && ui.input(|i| i.key_pressed(egui::Key::Enter)) && !app.is_busy {
                app.action_unlock(ctx);
            }
            if ui
                .add(secondary_button(if app.show_unlock_password { "Hide" } else { "Show" }))
                .clicked()
            {
                app.show_unlock_password = !app.show_unlock_password;
            }
        });

        if let Some(err) = &app.auth_error {
            ui.add_space(8.0);
            ui.label(egui::RichText::new(err).color(DANGER_CRIMSON).size(12.5));
        }

        ui.add_space(14.0);
        if app.is_busy {
            ui.horizontal(|ui| {
                ui.spinner();
                ui.label(egui::RichText::new(&app.busy_message).color(SYNC_CYAN));
            });
        } else if ui
            .add_sized(
                Vec2::new(ui.available_width(), 38.0),
                primary_button("Unlock Vault"),
            )
            .clicked()
        {
            app.action_unlock(ctx);
        }

        ui.add_space(14.0);
        ui.separator();
        ui.add_space(8.0);
        ui.horizontal(|ui| {
            ui.label(
                egui::RichText::new("Want to switch GitHub account or restore via Login QR?")
                    .size(12.0)
                    .color(TEXT_SUBTLE),
            );
            if ui.link("Logout & Switch Account").clicked() {
                app.logout_account_and_repository();
            }
        });
    });
}

fn render_onboarding_card(app: &mut ObsidianDesktopApp, ctx: &egui::Context, ui: &mut egui::Ui) {
    card_frame().show(ui, |ui| {
        ui.set_min_width(ui.available_width());

        // Mode selector tabs
        ui.horizontal(|ui| {
            let tab_w = (ui.available_width() - 8.0) / 2.0;
            let gh_selected = app.onboarding_tab == OnboardingTab::GitHubOrQr;
            if ui
                .add_sized(
                    Vec2::new(tab_w, 34.0),
                    if gh_selected {
                        primary_button("GitHub / Login QR")
                    } else {
                        secondary_button("GitHub / Login QR")
                    },
                )
                .clicked()
            {
                app.onboarding_tab = OnboardingTab::GitHubOrQr;
                app.auth_error = None;
            }

            let local_selected = app.onboarding_tab == OnboardingTab::LocalVault;
            if ui
                .add_sized(
                    Vec2::new(tab_w, 34.0),
                    if local_selected {
                        primary_button("Create Local Vault")
                    } else {
                        secondary_button("Create Local Vault")
                    },
                )
                .clicked()
            {
                app.onboarding_tab = OnboardingTab::LocalVault;
                app.auth_error = None;
            }
        });

        ui.add_space(14.0);

        match app.onboarding_tab {
            OnboardingTab::GitHubOrQr => render_github_or_qr_onboarding(app, ctx, ui),
            OnboardingTab::LocalVault => render_local_vault_onboarding(app, ctx, ui),
        }

        if let Some(err) = &app.auth_error {
            ui.add_space(10.0);
            ui.label(egui::RichText::new(err).color(DANGER_CRIMSON).size(12.5));
        }

        if app.is_busy {
            ui.add_space(10.0);
            ui.horizontal(|ui| {
                ui.spinner();
                ui.label(egui::RichText::new(&app.busy_message).color(SYNC_CYAN));
            });
        }
    });
}

fn render_github_or_qr_onboarding(
    app: &mut ObsidianDesktopApp,
    ctx: &egui::Context,
    ui: &mut egui::Ui,
) {
    // 1) If user already imported a verified Encrypted Login QR PNG, show Master Password decrypt panel
    if app.scanned_qr_payload.is_some() {
        elevated_card_frame(VAULT_EMERALD).show(ui, |ui| {
            ui.set_min_width(ui.available_width());
            status_pill(ui, "ENCRYPTED LOGIN QR VERIFIED", VAULT_EMERALD);
            ui.add_space(6.0);
            ui.label(
                egui::RichText::new(
                    "Enter your Master Password to decrypt your GitHub credentials and restore your encrypted vault.",
                )
                .size(12.5)
                .color(TEXT_MUTED),
            );
            ui.add_space(10.0);
            let resp = ui.add_sized(
                Vec2::new(ui.available_width(), 34.0),
                egui::TextEdit::singleline(&mut app.qr_master_password)
                    .password(true)
                    .hint_text("Master Password…"),
            );
            if resp.lost_focus() && ui.input(|i| i.key_pressed(egui::Key::Enter)) && !app.is_busy {
                app.action_restore_from_qr(ctx);
            }
            ui.add_space(10.0);
            ui.horizontal(|ui| {
                if ui
                    .add_enabled(!app.is_busy, primary_button("Decrypt & Login"))
                    .clicked()
                {
                    app.action_restore_from_qr(ctx);
                }
                if ui
                    .add_enabled(!app.is_busy, secondary_button("Cancel QR"))
                    .clicked()
                {
                    app.scanned_qr_payload = None;
                    app.qr_master_password.clear();
                    app.auth_error = None;
                }
            });
        });
        return;
    }

    // 2) Active GitHub OAuth Device Flow UI
    let device_state = app.device_auth.clone();
    match device_state {
        DeviceAuthState::Idle | DeviceAuthState::Error(_) => {
            ui.label(
                egui::RichText::new("Quick Login via Encrypted Login QR (from Android)")
                    .size(15.0)
                    .strong()
                    .color(TEXT_CHALK),
            );
            ui.label(
                egui::RichText::new(
                    "Import or drag & drop your ObsidianVault_LoginQR_*.png recovery card here — no GitHub browser sign-in, Repo name, or PAT needed.",
                )
                .size(12.5)
                .color(TEXT_MUTED),
            );
            ui.add_space(8.0);
            if ui
                .add_enabled(
                    !app.is_busy,
                    primary_button("Import Encrypted Login QR Image (PNG / JPG)")
                        .min_size(Vec2::new(ui.available_width(), 38.0)),
                )
                .clicked()
            {
                if let Some(path) = rfd::FileDialog::new()
                    .set_title("Select ObsidianVault Encrypted Login QR Image")
                    .add_filter("Images", &["png", "jpg", "jpeg", "webp"])
                    .pick_file()
                {
                    app.action_import_qr_file(path);
                }
            }

            ui.add_space(14.0);
            ui.separator();
            ui.add_space(12.0);

            ui.label(
                egui::RichText::new("Sign in with GitHub (Auto Private Repo)")
                    .size(15.0)
                    .strong()
                    .color(TEXT_CHALK),
            );
            ui.label(
                egui::RichText::new(
                    "Zero-backend GitHub Device Flow automatically connects or creates your private 'obsidian-vault-db' repository.",
                )
                .size(12.5)
                .color(TEXT_MUTED),
            );
            ui.add_space(8.0);
            if ui
                .add_enabled(
                    !app.is_busy,
                    secondary_button("Sign in with GitHub (Device Flow)")
                        .min_size(Vec2::new(ui.available_width(), 36.0)),
                )
                .clicked()
            {
                app.action_start_github_oauth(ctx, false);
            }

            if let DeviceAuthState::Error(err) = device_state {
                ui.add_space(8.0);
                ui.label(egui::RichText::new(err).color(DANGER_CRIMSON).size(12.5));
            }
        }
        DeviceAuthState::RequestingCode => {
            elevated_card_frame(SYNC_CYAN).show(ui, |ui| {
                ui.horizontal(|ui| {
                    ui.spinner();
                    ui.label("Requesting verification code from GitHub…");
                });
            });
        }
        DeviceAuthState::WaitingForUser {
            challenge,
            interval_secs,
        } => {
            render_device_waiting_panel(app, ctx, ui, &challenge, interval_secs);
        }
        DeviceAuthState::ProvisioningRepo => {
            elevated_card_frame(SYNC_CYAN).show(ui, |ui| {
                ui.horizontal(|ui| {
                    ui.spinner();
                    ui.label("Authorized! Setting up private repository 'obsidian-vault-db'…");
                });
            });
        }
        DeviceAuthState::ReadyForMasterPassword { provisioned } => {
            elevated_card_frame(VAULT_EMERALD).show(ui, |ui| {
                ui.set_min_width(ui.available_width());
                status_pill(
                    ui,
                    &format!("CONNECTED: @{}/{}", provisioned.owner, provisioned.repo),
                    VAULT_EMERALD,
                );
                ui.add_space(8.0);
                if provisioned.has_remote_vault {
                    ui.label(
                        egui::RichText::new(
                            "Existing encrypted cloud vault found! Enter your Master Password to decrypt & restore.",
                        )
                        .size(13.0)
                        .color(TEXT_CHALK),
                    );
                } else {
                    ui.label(
                        egui::RichText::new(
                            "Private repository ready! Create a strong Master Password (min 8 chars) to initialize your encrypted vault.",
                        )
                        .size(13.0)
                        .color(TEXT_CHALK),
                    );
                }
                ui.add_space(10.0);
                ui.add_sized(
                    Vec2::new(ui.available_width(), 34.0),
                    egui::TextEdit::singleline(&mut app.oauth_master_password)
                        .password(true)
                        .hint_text("Master Password…"),
                );
                if !provisioned.has_remote_vault {
                    ui.add_space(6.0);
                    ui.add_sized(
                        Vec2::new(ui.available_width(), 34.0),
                        egui::TextEdit::singleline(&mut app.oauth_master_confirm)
                            .password(true)
                            .hint_text("Confirm Master Password…"),
                    );
                    render_strength_meter(ui, &app.oauth_master_password);
                }
                ui.add_space(10.0);
                ui.horizontal(|ui| {
                    let btn_label = if provisioned.has_remote_vault {
                        "Decrypt & Restore Vault"
                    } else {
                        "Create & Sync Cloud Vault"
                    };
                    if ui
                        .add_enabled(!app.is_busy, primary_button(btn_label))
                        .clicked()
                    {
                        app.action_complete_oauth_setup(ctx, provisioned.clone());
                    }
                    if ui
                        .add_enabled(!app.is_busy, secondary_button("Cancel"))
                        .clicked()
                    {
                        app.cancel_oauth_flow();
                    }
                });
            });
        }
    }

    // 3) Collapsible Advanced Settings (OAuth Client ID + Manual Repo/PAT Restore)
    ui.add_space(14.0);
    ui.separator();
    ui.add_space(6.0);
    let adv_label = if app.show_advanced_auth {
        "▼ Advanced Settings (OAuth Client ID & Manual Repo / PAT)"
    } else {
        "▶ Advanced Settings (OAuth Client ID & Manual Repo / PAT)"
    };
    if ui
        .add(
            egui::Button::new(egui::RichText::new(adv_label).size(12.5).color(TEXT_MUTED))
                .frame(false),
        )
        .clicked()
    {
        app.show_advanced_auth = !app.show_advanced_auth;
    }

    if app.show_advanced_auth {
        ui.add_space(8.0);
        elevated_card_frame(NOTE_VIOLET).show(ui, |ui| {
            ui.set_min_width(ui.available_width());
            ui.label(
                egui::RichText::new("GitHub OAuth App Client ID (Device Flow)")
                    .size(12.5)
                    .strong()
                    .color(TEXT_CHALK),
            );
            ui.horizontal(|ui| {
                ui.add_sized(
                    Vec2::new(ui.available_width() - 80.0, 32.0),
                    egui::TextEdit::singleline(&mut app.custom_oauth_client_id_input)
                        .hint_text("Ov23li…"),
                );
                if ui.add(secondary_button("Save")).clicked() {
                    if let Ok(svc) = app.service.lock() {
                        let _ = svc.save_custom_oauth_client_id(&app.custom_oauth_client_id_input);
                    }
                    app.refresh_snapshot();
                    app.show_toast("OAuth Client ID saved.", false);
                }
            });

            ui.add_space(12.0);
            ui.separator();
            ui.add_space(8.0);
            ui.label(
                egui::RichText::new("Manual Repository & PAT Restore")
                    .size(13.0)
                    .strong()
                    .color(TEXT_CHALK),
            );
            ui.add_space(4.0);
            ui.horizontal(|ui| {
                let half = (ui.available_width() - 8.0) / 2.0;
                ui.add_sized(
                    Vec2::new(half, 32.0),
                    egui::TextEdit::singleline(&mut app.manual_owner).hint_text("GitHub Owner"),
                );
                ui.add_sized(
                    Vec2::new(half, 32.0),
                    egui::TextEdit::singleline(&mut app.manual_repo)
                        .hint_text("Repo (e.g. obsidian-vault-db)"),
                );
            });
            ui.add_space(4.0);
            ui.add_sized(
                Vec2::new(ui.available_width(), 32.0),
                egui::TextEdit::singleline(&mut app.manual_branch).hint_text("Branch (main)"),
            );
            ui.add_space(4.0);
            ui.add_sized(
                Vec2::new(ui.available_width(), 32.0),
                egui::TextEdit::singleline(&mut app.manual_pat)
                    .password(!app.show_manual_pat)
                    .hint_text("GitHub Personal Access Token (ghp_… / github_pat_…)"),
            );
            ui.add_space(4.0);
            ui.add_sized(
                Vec2::new(ui.available_width(), 32.0),
                egui::TextEdit::singleline(&mut app.manual_restore_password)
                    .password(true)
                    .hint_text("Vault Master Password"),
            );
            ui.add_space(8.0);
            if ui
                .add_enabled(
                    !app.is_busy,
                    secondary_button("Restore Vault via Manual Repo & PAT")
                        .min_size(Vec2::new(ui.available_width(), 34.0)),
                )
                .clicked()
            {
                app.action_restore_manual_pat(ctx);
            }
        });
    }
}

fn render_local_vault_onboarding(
    app: &mut ObsidianDesktopApp,
    ctx: &egui::Context,
    ui: &mut egui::Ui,
) {
    ui.label(
        egui::RichText::new("Initialize Offline AES-256-GCM Vault")
            .size(16.0)
            .strong()
            .color(TEXT_CHALK),
    );
    ui.label(
        egui::RichText::new(
            "Create a zero-knowledge local vault now. You can link GitHub Cloud Sync later in the Sync tab.",
        )
        .size(12.5)
        .color(TEXT_MUTED),
    );
    ui.add_space(12.0);

    ui.label(egui::RichText::new("Master Password (min 8 chars)").size(12.5).color(TEXT_MUTED));
    ui.add_sized(
        Vec2::new(ui.available_width(), 34.0),
        egui::TextEdit::singleline(&mut app.create_password)
            .password(!app.show_create_password)
            .hint_text("Choose a strong Master Password…"),
    );
    ui.add_space(6.0);
    ui.label(egui::RichText::new("Confirm Master Password").size(12.5).color(TEXT_MUTED));
    ui.add_sized(
        Vec2::new(ui.available_width(), 34.0),
        egui::TextEdit::singleline(&mut app.create_confirm)
            .password(!app.show_create_password)
            .hint_text("Re-enter Master Password…"),
    );
    ui.checkbox(&mut app.show_create_password, "Show passwords");
    render_strength_meter(ui, &app.create_password);

    ui.add_space(12.0);
    if ui
        .add_enabled(
            !app.is_busy,
            primary_button("Create Encrypted Vault").min_size(Vec2::new(ui.available_width(), 38.0)),
        )
        .clicked()
    {
        app.action_create_local_vault(ctx);
    }
}

pub fn render_device_waiting_panel(
    app: &mut ObsidianDesktopApp,
    ctx: &egui::Context,
    ui: &mut egui::Ui,
    challenge: &obsidian_core::github::DeviceCodeChallenge,
    interval_secs: u64,
) {
    let remaining_secs = ((challenge.expires_at_millis - current_epoch_millis()) / 1000).max(0);
    let mins = remaining_secs / 60;
    let secs = remaining_secs % 60;

    elevated_card_frame(SYNC_CYAN).show(ui, |ui| {
        ui.set_min_width(ui.available_width());
        ui.horizontal(|ui| {
            ui.spinner();
            ui.label(
                egui::RichText::new("Waiting for GitHub Authorization…")
                    .strong()
                    .color(SYNC_CYAN),
            );
            ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                ui.label(
                    egui::RichText::new(format!("{mins:02}:{secs:02}"))
                        .monospace()
                        .color(WARNING_AMBER),
                );
            });
        });

        ui.add_space(10.0);
        ui.vertical_centered(|ui| {
            egui::Frame::none()
                .fill(OBSIDIAN_SURFACE_ELEVATED)
                .inner_margin(egui::Margin::symmetric(20.0, 12.0))
                .rounding(egui::Rounding::same(12.0))
                .show(ui, |ui| {
                    ui.label(
                        egui::RichText::new(&challenge.user_code)
                            .monospace()
                            .size(26.0)
                            .strong()
                            .color(VAULT_EMERALD),
                    );
                });
            ui.add_space(6.0);
            ui.label(
                egui::RichText::new(format!(
                    "Paste this code at {} (polling every {interval_secs}s)",
                    challenge.verification_uri
                ))
                .size(12.0)
                .color(TEXT_MUTED),
            );
        });

        ui.add_space(10.0);
        ui.horizontal(|ui| {
            if ui.add(primary_button("Copy Code & Open GitHub")).clicked() {
                app.copy_to_clipboard(
                    ctx,
                    &challenge.user_code,
                    &format!("Copied {} — opening browser…", challenge.user_code),
                );
                let _ = open::that(&challenge.verification_uri);
            }
            if ui.add(secondary_button("Cancel")).clicked() {
                app.cancel_oauth_flow();
            }
        });
    });
}

pub fn render_strength_meter(ui: &mut egui::Ui, password: &str) {
    if password.is_empty() {
        return;
    }
    let strength = evaluate_password_strength(password);
    let color = match strength.level {
        StrengthLevel::Weak => DANGER_CRIMSON,
        StrengthLevel::Fair => WARNING_AMBER,
        StrengthLevel::Strong => SYNC_CYAN,
        StrengthLevel::Fortress => VAULT_EMERALD,
    };

    ui.add_space(6.0);
    ui.horizontal(|ui| {
        ui.label(
            egui::RichText::new(format!(
                "Strength: {} ({:.0} bits)",
                strength.level.label(),
                strength.entropy_bits
            ))
            .size(12.0)
            .color(color),
        );
    });
    ui.add(
        egui::ProgressBar::new(strength.score)
            .fill(color)
            .desired_height(6.0),
    );
}
