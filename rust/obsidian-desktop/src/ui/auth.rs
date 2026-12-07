use crate::app::{DeviceAuthState, ObsidianDesktopApp, OnboardingTab};
use crate::theme::{
    action_button_with_icon, display_font, elevated_card_frame, ghost_icon_button,
    obsidian_card_frame, obsidian_emblem, paint_radial_glow, password_strength_meter,
    primary_button, secondary_button, segmented_two_choice, status_pill, with_alpha,
    DANGER_CRIMSON, NOTE_VIOLET, OBSIDIAN_BG, OBSIDIAN_OUTLINE, OBSIDIAN_SURFACE,
    OBSIDIAN_SURFACE_ELEVATED, ON_PRIMARY, SYNC_CYAN, TEXT_CHALK, TEXT_MUTED, TEXT_SUBTLE,
    VAULT_EMERALD, WARNING_AMBER,
};
use crate::ui::icons::{draw_icon, MaterialIcon};
use eframe::egui::{self, Color32, Pos2, Rounding, Stroke, Vec2};
use obsidian_core::crypto::current_epoch_millis;

pub fn render_auth_screen(
    app: &mut ObsidianDesktopApp,
    ctx: &egui::Context,
    ui: &mut egui::Ui,
) {
    // Replicate Android AuthLockScreen ambient radial glows (emerald top-left, cyan bottom-right)
    let full_rect = ui.max_rect();
    let min_dim = full_rect.width().min(full_rect.height()).max(1.0);
    paint_radial_glow(
        ui.painter(),
        Pos2::new(
            full_rect.left() + full_rect.width() * 0.25,
            full_rect.top() + full_rect.height() * 0.14,
        ),
        min_dim * 0.72,
        VAULT_EMERALD,
        0.16,
    );
    paint_radial_glow(
        ui.painter(),
        Pos2::new(
            full_rect.left() + full_rect.width() * 0.85,
            full_rect.top() + full_rect.height() * 0.85,
        ),
        min_dim * 0.65,
        SYNC_CYAN,
        0.12,
    );

    egui::ScrollArea::vertical()
        .auto_shrink([false, false])
        .show(ui, |ui| {
            ui.vertical_centered(|ui| {
                ui.add_space(28.0);

                // Exact Android hero: 104dp ObsidianShieldEmblem + Space Grotesk title + CryptoStatusPill
                obsidian_emblem(ui, app.logo_texture.as_ref(), 104.0, true);
                ui.add_space(12.0);
                ui.label(
                    egui::RichText::new("ObsidianVault")
                        .font(display_font(32.0))
                        .strong()
                        .color(TEXT_CHALK),
                );
                ui.add_space(6.0);
                status_pill(
                    ui,
                    "RUST CORE · AES-256-GCM · GITHUB SYNC",
                    VAULT_EMERALD,
                );
                ui.add_space(24.0);

                let card_width = (ui.available_width() - 32.0).clamp(320.0, 500.0);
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
    obsidian_card_frame().show(ui, |ui| {
        ui.set_min_width(ui.available_width());
        ui.horizontal(|ui| {
            draw_icon(ui, MaterialIcon::Lock, 22.0, VAULT_EMERALD);
            ui.add_space(6.0);
            ui.label(
                egui::RichText::new("Unlock Vault")
                    .font(display_font(19.0))
                    .strong()
                    .color(TEXT_CHALK),
            );
        });
        ui.add_space(4.0);
        ui.label(
            egui::RichText::new(
                "Enter your Master Password to derive the AES-256-GCM key locally inside zeroizing Rust RAM.",
            )
            .size(13.0)
            .color(TEXT_MUTED),
        );

        if app.github_config.is_configured() {
            ui.add_space(10.0);
            status_pill(ui, &app.github_config.repo_label(), SYNC_CYAN);
        }

        ui.add_space(16.0);
        ui.label(egui::RichText::new("Master Password").size(12.0).color(TEXT_MUTED));
        ui.add_space(4.0);
        ui.horizontal(|ui| {
            let input_w = (ui.available_width() - 42.0).max(160.0);
            let resp = ui.add_sized(
                Vec2::new(input_w, 42.0),
                egui::TextEdit::singleline(&mut app.unlock_password)
                    .password(!app.show_unlock_password)
                    .hint_text("Enter Master Password…"),
            );
            if resp.lost_focus() && ui.input(|i| i.key_pressed(egui::Key::Enter)) && !app.is_busy {
                app.action_unlock(ctx);
            }
            if ghost_icon_button(
                ui,
                MaterialIcon::Visibility,
                if app.show_unlock_password { VAULT_EMERALD } else { TEXT_MUTED },
                if app.show_unlock_password { "Hide password" } else { "Show password" },
            )
            .clicked()
            {
                app.show_unlock_password = !app.show_unlock_password;
            }
        });

        if let Some(err) = &app.auth_error {
            ui.add_space(8.0);
            ui.label(egui::RichText::new(err).color(DANGER_CRIMSON).size(12.5));
        }

        ui.add_space(16.0);
        if app.is_busy {
            ui.horizontal(|ui| {
                ui.spinner();
                ui.label(egui::RichText::new(&app.busy_message).color(SYNC_CYAN));
            });
        } else if action_button_with_icon(
            ui,
            "Unlock Vault",
            MaterialIcon::Lock,
            ui.available_width(),
            48.0,
            VAULT_EMERALD,
            Color32::TRANSPARENT,
            ON_PRIMARY,
            true,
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
                egui::RichText::new("Switch GitHub account or restore via Login QR?")
                    .size(12.0)
                    .color(TEXT_SUBTLE),
            );
            if ui
                .add(
                    egui::Button::new(
                        egui::RichText::new("Logout & Switch").size(12.0).strong().color(DANGER_CRIMSON),
                    )
                    .frame(false),
                )
                .clicked()
            {
                app.logout_account_and_repository();
            }
        });
    });
}

fn render_onboarding_card(app: &mut ObsidianDesktopApp, ctx: &egui::Context, ui: &mut egui::Ui) {
    obsidian_card_frame().show(ui, |ui| {
        ui.set_min_width(ui.available_width());

        // Exact Android SingleChoiceSegmentedButtonRow: "GitHub / QR" | "Local Vault"
        if let Some(left_clicked) = segmented_two_choice(
            ui,
            "GitHub / QR",
            "Local Vault",
            app.onboarding_tab == OnboardingTab::GitHubOrQr,
        ) {
            app.onboarding_tab = if left_clicked {
                OnboardingTab::GitHubOrQr
            } else {
                OnboardingTab::LocalVault
            };
            app.auth_error = None;
        }

        ui.add_space(16.0);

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
    // 1) Scanned / imported Encrypted Login QR panel
    if app.scanned_qr_payload.is_some() {
        elevated_card_frame(VAULT_EMERALD).show(ui, |ui| {
            ui.set_min_width(ui.available_width());
            status_pill(ui, "ENCRYPTED LOGIN QR VERIFIED", VAULT_EMERALD);
            ui.add_space(8.0);
            ui.label(
                egui::RichText::new(
                    "Enter your Master Password to decrypt your GitHub credentials and restore your encrypted cloud vault.",
                )
                .size(12.5)
                .color(TEXT_MUTED),
            );
            ui.add_space(10.0);
            let resp = ui.add_sized(
                Vec2::new(ui.available_width(), 40.0),
                egui::TextEdit::singleline(&mut app.qr_master_password)
                    .password(true)
                    .hint_text("Master Password…"),
            );
            if resp.lost_focus() && ui.input(|i| i.key_pressed(egui::Key::Enter)) && !app.is_busy {
                app.action_restore_from_qr(ctx);
            }
            ui.add_space(12.0);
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

    // 2) GitHub Device Flow & Login QR Import (matches Android AuthLockScreen hierarchy)
    let device_state = app.device_auth.clone();
    match device_state {
        DeviceAuthState::Idle | DeviceAuthState::Error(_) => {
            ui.horizontal(|ui| {
                draw_icon(ui, MaterialIcon::CloudSync, 22.0, SYNC_CYAN);
                ui.add_space(6.0);
                ui.label(
                    egui::RichText::new("Sign in with GitHub or Login QR")
                        .font(display_font(18.0))
                        .strong()
                        .color(TEXT_CHALK),
                );
            });
            ui.add_space(4.0);
            ui.label(
                egui::RichText::new(
                    "Auto-creates private repo 'obsidian-vault-db', or drop/import your Android Encrypted Login QR PNG to log in immediately.",
                )
                .size(12.5)
                .color(TEXT_MUTED),
            );
            ui.add_space(14.0);

            // Primary emerald button: Import Encrypted Login QR (drag & drop supported!)
            if action_button_with_icon(
                ui,
                "Import / Drop Encrypted Login QR PNG",
                MaterialIcon::QrCode,
                ui.available_width(),
                48.0,
                VAULT_EMERALD,
                Color32::TRANSPARENT,
                ON_PRIMARY,
                !app.is_busy,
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

            ui.add_space(10.0);

            // Outlined cyan button: Sign in with GitHub (Device Flow)
            if action_button_with_icon(
                ui,
                "Sign in with GitHub (Auto-Repo)",
                MaterialIcon::CloudSync,
                ui.available_width(),
                46.0,
                OBSIDIAN_SURFACE_ELEVATED,
                with_alpha(SYNC_CYAN, 150),
                SYNC_CYAN,
                !app.is_busy,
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
                    ui.label("Requesting Device Flow verification code from GitHub…");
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
                            "Private repository ready! Create a strong Master Password (min 8 chars) to initialize your vault.",
                        )
                        .size(13.0)
                        .color(TEXT_CHALK),
                    );
                }
                ui.add_space(10.0);
                ui.add_sized(
                    Vec2::new(ui.available_width(), 38.0),
                    egui::TextEdit::singleline(&mut app.oauth_master_password)
                        .password(true)
                        .hint_text("Master Password…"),
                );
                if !provisioned.has_remote_vault {
                    ui.add_space(6.0);
                    ui.add_sized(
                        Vec2::new(ui.available_width(), 38.0),
                        egui::TextEdit::singleline(&mut app.oauth_master_confirm)
                            .password(true)
                            .hint_text("Confirm Master Password…"),
                    );
                    password_strength_meter(ui, &app.oauth_master_password);
                }
                ui.add_space(12.0);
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

    // 3) Collapsible Advanced Settings row matching Android Tune icon + Chevron
    ui.add_space(14.0);
    ui.separator();
    ui.add_space(6.0);
    let adv_resp = ui
        .horizontal(|ui| {
            draw_icon(ui, MaterialIcon::Tune, 18.0, SYNC_CYAN);
            ui.add_space(4.0);
            ui.label(
                egui::RichText::new("Advanced Settings (OAuth Client ID & Manual PAT)")
                    .size(12.5)
                    .strong()
                    .color(TEXT_MUTED),
            );
            ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                draw_icon(
                    ui,
                    if app.show_advanced_auth {
                        MaterialIcon::ChevronUp
                    } else {
                        MaterialIcon::ChevronDown
                    },
                    18.0,
                    TEXT_MUTED,
                );
            });
        })
        .response
        .interact(egui::Sense::click());
    if adv_resp.clicked() {
        app.show_advanced_auth = !app.show_advanced_auth;
    }

    if app.show_advanced_auth {
        ui.add_space(8.0);
        elevated_card_frame(NOTE_VIOLET).show(ui, |ui| {
            ui.set_min_width(ui.available_width());
            ui.label(
                egui::RichText::new("GitHub OAuth Device Flow Client ID")
                    .size(12.5)
                    .strong()
                    .color(TEXT_CHALK),
            );
            ui.add_space(4.0);
            ui.horizontal(|ui| {
                ui.add_sized(
                    Vec2::new((ui.available_width() - 80.0).max(140.0), 36.0),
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
            ui.add_space(6.0);
            ui.horizontal(|ui| {
                let half = (ui.available_width() - 8.0) / 2.0;
                ui.add_sized(
                    Vec2::new(half, 36.0),
                    egui::TextEdit::singleline(&mut app.manual_owner).hint_text("GitHub Owner"),
                );
                ui.add_sized(
                    Vec2::new(half, 36.0),
                    egui::TextEdit::singleline(&mut app.manual_repo)
                        .hint_text("Repo (obsidian-vault-db)"),
                );
            });
            ui.add_space(6.0);
            ui.add_sized(
                Vec2::new(ui.available_width(), 36.0),
                egui::TextEdit::singleline(&mut app.manual_branch).hint_text("Branch (main)"),
            );
            ui.add_space(6.0);
            ui.add_sized(
                Vec2::new(ui.available_width(), 36.0),
                egui::TextEdit::singleline(&mut app.manual_pat)
                    .password(!app.show_manual_pat)
                    .hint_text("GitHub Personal Access Token (ghp_… / github_pat_…)"),
            );
            ui.add_space(6.0);
            ui.add_sized(
                Vec2::new(ui.available_width(), 36.0),
                egui::TextEdit::singleline(&mut app.manual_restore_password)
                    .password(true)
                    .hint_text("Vault Master Password"),
            );
            ui.add_space(10.0);
            if action_button_with_icon(
                ui,
                "Restore Vault via Manual Repo & PAT",
                MaterialIcon::CloudDownload,
                ui.available_width(),
                42.0,
                OBSIDIAN_SURFACE,
                OBSIDIAN_OUTLINE,
                TEXT_CHALK,
                !app.is_busy,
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
    ui.horizontal(|ui| {
        draw_icon(ui, MaterialIcon::Shield, 22.0, VAULT_EMERALD);
        ui.add_space(6.0);
        ui.label(
            egui::RichText::new("Create Encrypted Local Vault")
                .font(display_font(18.0))
                .strong()
                .color(TEXT_CHALK),
        );
    });
    ui.add_space(4.0);
    ui.label(
        egui::RichText::new(
            "Initialize a zero-knowledge AES-256-GCM vault now. You can link GitHub Cloud Sync anytime later in the Sync tab.",
        )
        .size(12.5)
        .color(TEXT_MUTED),
    );
    ui.add_space(14.0);

    ui.label(egui::RichText::new("Master Password (min 8 chars)").size(12.0).color(TEXT_MUTED));
    ui.add_space(4.0);
    ui.add_sized(
        Vec2::new(ui.available_width(), 38.0),
        egui::TextEdit::singleline(&mut app.create_password)
            .password(!app.show_create_password)
            .hint_text("Choose a strong Master Password…"),
    );
    ui.add_space(8.0);
    ui.label(egui::RichText::new("Confirm Master Password").size(12.0).color(TEXT_MUTED));
    ui.add_space(4.0);
    ui.add_sized(
        Vec2::new(ui.available_width(), 38.0),
        egui::TextEdit::singleline(&mut app.create_confirm)
            .password(!app.show_create_password)
            .hint_text("Re-enter Master Password…"),
    );
    ui.add_space(4.0);
    ui.checkbox(&mut app.show_create_password, "Show passwords");
    password_strength_meter(ui, &app.create_password);

    ui.add_space(14.0);
    if action_button_with_icon(
        ui,
        "Create Encrypted Vault",
        MaterialIcon::Shield,
        ui.available_width(),
        48.0,
        VAULT_EMERALD,
        Color32::TRANSPARENT,
        ON_PRIMARY,
        !app.is_busy,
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
                .fill(OBSIDIAN_BG)
                .stroke(Stroke::new(1.0_f32, with_alpha(VAULT_EMERALD, 110)))
                .inner_margin(egui::Margin::symmetric(20.0, 12.0))
                .rounding(Rounding::same(14.0))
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

        ui.add_space(12.0);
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
