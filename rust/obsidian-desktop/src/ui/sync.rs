use crate::app::{format_timestamp, ActiveModal, DeviceAuthState, ObsidianDesktopApp};
use crate::theme::{
    card_frame, danger_button, elevated_card_frame, primary_button, secondary_button, status_pill,
    DANGER_CRIMSON, NOTE_VIOLET, SYNC_CYAN, TEXT_CHALK, TEXT_MUTED, TEXT_SUBTLE, VAULT_EMERALD,
    WARNING_AMBER,
};
use crate::ui::auth::render_device_waiting_panel;
use eframe::egui::{self, Vec2};
use obsidian_core::models::GitHubAuthMethod;

pub fn render_sync_screen(app: &mut ObsidianDesktopApp, ctx: &egui::Context, ui: &mut egui::Ui) {
    ui.label(
        egui::RichText::new("GitHub Cloud Sync")
            .size(24.0)
            .strong()
            .color(TEXT_CHALK),
    );
    ui.label(
        egui::RichText::new(
            "Zero-knowledge encrypted repository sync compatible with ObsidianVault Android & Windows.",
        )
        .size(12.5)
        .color(TEXT_MUTED),
    );
    ui.add_space(14.0);

    egui::ScrollArea::vertical()
        .auto_shrink([false, false])
        .show(ui, |ui| {
            let max_w = ui.available_width().min(760.0);
            ui.allocate_ui_with_layout(
                Vec2::new(max_w, 0.0),
                egui::Layout::top_down(egui::Align::LEFT),
                |ui| {
                    // 1) Connection & Sync Action Card
                    card_frame().show(ui, |ui| {
                        ui.set_min_width(ui.available_width());
                        if app.github_config.is_configured() {
                            ui.horizontal(|ui| {
                                status_pill(ui, "CONNECTED", VAULT_EMERALD);
                                let auth_label = match app.github_config.auth_method {
                                    Some(GitHubAuthMethod::OauthAuto) => "GitHub OAuth Auto-Repo",
                                    _ => "Manual Repository / PAT",
                                };
                                status_pill(ui, auth_label, SYNC_CYAN);
                            });
                            ui.add_space(8.0);
                            ui.label(
                                egui::RichText::new(app.github_config.repo_label())
                                    .monospace()
                                    .size(16.0)
                                    .strong()
                                    .color(TEXT_CHALK),
                            );
                            ui.label(
                                egui::RichText::new(format!(
                                    "Last sync: {} {}",
                                    format_timestamp(app.github_config.last_sync_epoch_ms),
                                    if app.github_config.last_sync_summary.is_empty() {
                                        String::new()
                                    } else {
                                        format!("· {}", app.github_config.last_sync_summary)
                                    }
                                ))
                                .size(12.5)
                                .color(TEXT_MUTED),
                            );

                            ui.add_space(10.0);
                            ui.horizontal(|ui| {
                                status_pill(
                                    ui,
                                    &format!("TO PUSH: {}", app.pending_counts.to_push),
                                    if app.pending_counts.to_push > 0 {
                                        WARNING_AMBER
                                    } else {
                                        TEXT_MUTED
                                    },
                                );
                                status_pill(
                                    ui,
                                    &format!("TO DELETE: {}", app.pending_counts.to_delete),
                                    if app.pending_counts.to_delete > 0 {
                                        DANGER_CRIMSON
                                    } else {
                                        TEXT_MUTED
                                    },
                                );
                                status_pill(
                                    ui,
                                    &format!("CONFLICTS: {}", app.pending_counts.conflicts),
                                    if app.pending_counts.conflicts > 0 {
                                        DANGER_CRIMSON
                                    } else {
                                        TEXT_MUTED
                                    },
                                );
                            });

                            ui.add_space(14.0);
                            ui.horizontal_wrapped(|ui| {
                                if ui
                                    .add_enabled(!app.is_busy, primary_button("Push to GitHub"))
                                    .clicked()
                                {
                                    app.action_sync_push(ctx);
                                }
                                if ui
                                    .add_enabled(!app.is_busy, secondary_button("Pull from GitHub"))
                                    .clicked()
                                {
                                    app.action_sync_pull(ctx);
                                }
                                if ui
                                    .add_enabled(
                                        !app.is_busy,
                                        secondary_button("Show Encrypted Login QR"),
                                    )
                                    .clicked()
                                {
                                    app.action_generate_login_qr(ctx);
                                }
                                if ui
                                    .add_enabled(!app.is_busy, danger_button("Logout Account & Repo"))
                                    .clicked()
                                {
                                    app.active_modal = ActiveModal::ConfirmLogout;
                                }
                            });
                        } else {
                            status_pill(ui, "NOT CONNECTED", WARNING_AMBER);
                            ui.add_space(8.0);
                            ui.label(
                                egui::RichText::new("Connect Your GitHub Private Vault")
                                    .size(16.0)
                                    .strong()
                                    .color(TEXT_CHALK),
                            );
                            ui.label(
                                egui::RichText::new(
                                    "Sign in with GitHub Device Flow to auto-create and sync your private 'obsidian-vault-db' repository.",
                                )
                                .size(12.5)
                                .color(TEXT_MUTED),
                            );
                            ui.add_space(10.0);

                            let device_state = app.device_auth.clone();
                            match device_state {
                                DeviceAuthState::Idle | DeviceAuthState::Error(_) => {
                                    if ui
                                        .add_enabled(
                                            !app.is_busy,
                                            primary_button("Connect with GitHub (Auto-Repo)"),
                                        )
                                        .clicked()
                                    {
                                        app.action_start_github_oauth(ctx, true);
                                    }
                                    if let DeviceAuthState::Error(err) = device_state {
                                        ui.add_space(6.0);
                                        ui.label(
                                            egui::RichText::new(err)
                                                .color(DANGER_CRIMSON)
                                                .size(12.5),
                                        );
                                    }
                                }
                                DeviceAuthState::RequestingCode => {
                                    ui.horizontal(|ui| {
                                        ui.spinner();
                                        ui.label("Requesting GitHub Device Flow code…");
                                    });
                                }
                                DeviceAuthState::WaitingForUser {
                                    challenge,
                                    interval_secs,
                                } => {
                                    render_device_waiting_panel(
                                        app,
                                        ctx,
                                        ui,
                                        &challenge,
                                        interval_secs,
                                    );
                                }
                                DeviceAuthState::ProvisioningRepo => {
                                    ui.horizontal(|ui| {
                                        ui.spinner();
                                        ui.label("Provisioning 'obsidian-vault-db' repository…");
                                    });
                                }
                                DeviceAuthState::ReadyForMasterPassword { .. } => {}
                            }
                        }

                        if app.is_busy {
                            ui.add_space(10.0);
                            ui.horizontal(|ui| {
                                ui.spinner();
                                ui.label(egui::RichText::new(&app.busy_message).color(SYNC_CYAN));
                            });
                        }
                    });

                    ui.add_space(14.0);

                    // 2) Collapsible Advanced Settings (OAuth Client ID + Manual Repo / PAT)
                    card_frame().show(ui, |ui| {
                        ui.set_min_width(ui.available_width());
                        let label = if app.show_advanced_sync {
                            "▼ Advanced Settings (OAuth Client ID & Manual Repo / PAT)"
                        } else {
                            "▶ Advanced Settings (OAuth Client ID & Manual Repo / PAT)"
                        };
                        if ui
                            .add(
                                egui::Button::new(
                                    egui::RichText::new(label).strong().color(TEXT_CHALK),
                                )
                                .frame(false),
                            )
                            .clicked()
                        {
                            app.show_advanced_sync = !app.show_advanced_sync;
                        }

                        if app.show_advanced_sync {
                            ui.add_space(10.0);
                            elevated_card_frame(NOTE_VIOLET).show(ui, |ui| {
                                ui.set_min_width(ui.available_width());
                                ui.label(
                                    egui::RichText::new("GitHub OAuth App Client ID")
                                        .size(12.5)
                                        .strong()
                                        .color(TEXT_CHALK),
                                );
                                ui.horizontal(|ui| {
                                    ui.add_sized(
                                        Vec2::new(ui.available_width() - 90.0, 32.0),
                                        egui::TextEdit::singleline(
                                            &mut app.custom_oauth_client_id_input,
                                        )
                                        .hint_text("Ov23li…"),
                                    );
                                    if ui.add(secondary_button("Save ID")).clicked() {
                                        if let Ok(svc) = app.service.lock() {
                                            let _ = svc.save_custom_oauth_client_id(
                                                &app.custom_oauth_client_id_input,
                                            );
                                        }
                                        app.refresh_snapshot();
                                        app.show_toast("OAuth Client ID saved.", false);
                                    }
                                });

                                ui.add_space(12.0);
                                ui.separator();
                                ui.add_space(8.0);
                                ui.label(
                                    egui::RichText::new("Manual Repository & PAT Configuration")
                                        .size(13.0)
                                        .strong()
                                        .color(TEXT_CHALK),
                                );
                                ui.add_space(6.0);
                                ui.horizontal(|ui| {
                                    let half = (ui.available_width() - 8.0) / 2.0;
                                    ui.add_sized(
                                        Vec2::new(half, 32.0),
                                        egui::TextEdit::singleline(&mut app.manual_owner)
                                            .hint_text("GitHub Owner"),
                                    );
                                    ui.add_sized(
                                        Vec2::new(half, 32.0),
                                        egui::TextEdit::singleline(&mut app.manual_repo)
                                            .hint_text("Repository Name"),
                                    );
                                });
                                ui.add_space(4.0);
                                ui.add_sized(
                                    Vec2::new(ui.available_width(), 32.0),
                                    egui::TextEdit::singleline(&mut app.manual_branch)
                                        .hint_text("Branch (main)"),
                                );
                                ui.add_space(4.0);
                                ui.horizontal(|ui| {
                                    ui.add_sized(
                                        Vec2::new(ui.available_width() - 68.0, 32.0),
                                        egui::TextEdit::singleline(&mut app.manual_pat)
                                            .password(!app.show_manual_pat)
                                            .hint_text(
                                                "Personal Access Token (leave blank to keep existing)",
                                            ),
                                    );
                                    if ui
                                        .add(secondary_button(if app.show_manual_pat {
                                            "Hide"
                                        } else {
                                            "Show"
                                        }))
                                        .clicked()
                                    {
                                        app.show_manual_pat = !app.show_manual_pat;
                                    }
                                });

                                if let Some((msg, ok)) = &app.sync_connection_status {
                                    ui.add_space(6.0);
                                    ui.label(
                                        egui::RichText::new(msg)
                                            .size(12.0)
                                            .color(if *ok { VAULT_EMERALD } else { DANGER_CRIMSON }),
                                    );
                                }

                                ui.add_space(10.0);
                                ui.horizontal(|ui| {
                                    if ui
                                        .add_enabled(
                                            !app.is_busy,
                                            secondary_button("Test Connection"),
                                        )
                                        .clicked()
                                    {
                                        app.action_test_github_connection(ctx);
                                    }
                                    if ui
                                        .add_enabled(!app.is_busy, primary_button("Save Manual Config"))
                                        .clicked()
                                    {
                                        let res = app
                                            .service
                                            .lock()
                                            .map_err(|_| "Internal lock error".to_string())
                                            .and_then(|s| {
                                                s.save_manual_github_config(
                                                    &app.manual_owner,
                                                    &app.manual_repo,
                                                    &app.manual_branch,
                                                    &app.manual_pat,
                                                )
                                                .map_err(|e| e.to_string())
                                            });
                                        match res {
                                            Ok(()) => {
                                                app.manual_pat.clear();
                                                app.refresh_snapshot();
                                                app.append_sync_log(
                                                    "CONFIG",
                                                    "Manual GitHub repo & token saved (OS-protected).",
                                                    false,
                                                );
                                                app.show_toast(
                                                    "GitHub configuration saved securely.",
                                                    false,
                                                );
                                            }
                                            Err(e) => app.show_toast(e, true),
                                        }
                                    }
                                });
                            });
                        }
                    });

                    ui.add_space(14.0);

                    // 3) Sync Activity Log
                    card_frame().show(ui, |ui| {
                        ui.set_min_width(ui.available_width());
                        ui.label(
                            egui::RichText::new("Sync Activity Log")
                                .size(15.0)
                                .strong()
                                .color(TEXT_CHALK),
                        );
                        ui.add_space(6.0);
                        if app.sync_logs.is_empty() {
                            ui.label(
                                egui::RichText::new("No sync operations recorded in this session yet.")
                                    .size(12.5)
                                    .color(TEXT_SUBTLE),
                            );
                        } else {
                            for entry in &app.sync_logs {
                                ui.horizontal(|ui| {
                                    ui.label(
                                        egui::RichText::new(format!(
                                            "[{}] {}",
                                            format_timestamp(entry.timestamp),
                                            entry.action
                                        ))
                                        .monospace()
                                        .size(11.5)
                                        .color(if entry.is_error {
                                            DANGER_CRIMSON
                                        } else {
                                            SYNC_CYAN
                                        }),
                                    );
                                    ui.label(
                                        egui::RichText::new(&entry.detail)
                                            .size(12.0)
                                            .color(TEXT_CHALK),
                                    );
                                });
                            }
                        }
                    });
                },
            );
        });
}
