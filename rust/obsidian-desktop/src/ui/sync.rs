use crate::app::{format_timestamp, ActiveModal, DeviceAuthState, ObsidianDesktopApp};
use crate::theme::{
    action_button_with_icon, display_font, ghost_icon_button, obsidian_card_frame,
    obsidian_card_frame_tinted, secondary_button, status_pill, with_alpha, DANGER_CRIMSON,
    FILE_BLUE, NOTE_VIOLET, OBSIDIAN_BG, OBSIDIAN_OUTLINE, OBSIDIAN_SURFACE,
    OBSIDIAN_SURFACE_ELEVATED, OBSIDIAN_SURFACE_HIGHEST, ON_PRIMARY, SYNC_CYAN, TEXT_CHALK,
    TEXT_MUTED, TEXT_SUBTLE, VAULT_EMERALD, WARNING_AMBER,
};
use crate::ui::auth::render_device_waiting_panel;
use crate::ui::icons::{draw_icon, paint_icon_in_rect, MaterialIcon};
use eframe::egui::{self, Color32, Pos2, Rect, Rounding, Sense, Stroke, Vec2};
use obsidian_core::built_in_github_oauth_client_id;
use obsidian_core::github::DEFAULT_VAULT_REPO;
use obsidian_core::models::{GitHubAuthMethod, VaultCategory};

pub fn render_sync_screen(app: &mut ObsidianDesktopApp, ctx: &egui::Context, ui: &mut egui::Ui) {
    let available_w = ui.available_width();
    let content_w = available_w.min(720.0);
    let side_pad = ((available_w - content_w) * 0.5).max(0.0);

    egui::ScrollArea::vertical()
        .auto_shrink([false, false])
        .show(ui, |ui| {
            ui.horizontal(|ui| {
                if side_pad > 0.0 {
                    ui.add_space(side_pad);
                }
                ui.allocate_ui_with_layout(
                    Vec2::new(content_w, 0.0),
                    egui::Layout::top_down(egui::Align::LEFT),
                    |ui| {
                        render_sync_column(app, ctx, ui);
                    },
                );
            });
        });
}

fn render_sync_column(app: &mut ObsidianDesktopApp, ctx: &egui::Context, ui: &mut egui::Ui) {
    // 1) Exact Android Header
    ui.label(
        egui::RichText::new("GitHub Cloud Sync")
            .font(display_font(26.0))
            .strong()
            .color(TEXT_CHALK),
    );
    ui.add_space(4.0);
    status_pill(ui, "AUTO-REPO · ZERO-KNOWLEDGE BLOBS", SYNC_CYAN);
    ui.add_space(14.0);

    // 2) Primary Card: Active Sync Controls OR Zero-Config GitHub OAuth Sign-In
    let primary_border = if app.github_config.is_configured() {
        with_alpha(SYNC_CYAN, 115)
    } else {
        OBSIDIAN_OUTLINE
    };
    obsidian_card_frame_tinted(OBSIDIAN_SURFACE, primary_border).show(ui, |ui| {
        ui.set_min_width(ui.available_width());
        if app.github_config.is_configured() {
            render_connected_sync_card(app, ctx, ui);
        } else {
            render_disconnected_sync_card(app, ctx, ui);
        }
    });

    ui.add_space(14.0);

    // 3) Exact Android "GitHub Database Layout" Folder Tree Card
    let account_count = app
        .items
        .iter()
        .filter(|i| i.category == VaultCategory::Account)
        .count();
    let note_count = app
        .items
        .iter()
        .filter(|i| i.category == VaultCategory::Note)
        .count();
    let file_count = app
        .items
        .iter()
        .filter(|i| i.category == VaultCategory::File)
        .count();

    obsidian_card_frame().show(ui, |ui| {
        ui.set_min_width(ui.available_width());
        ui.label(
            egui::RichText::new("GitHub Database Layout")
                .font(display_font(17.0))
                .strong()
                .color(TEXT_CHALK),
        );
        ui.add_space(4.0);
        ui.label(
            egui::RichText::new(
                "Every record is encrypted with AES-256-GCM before leaving your device and organized into category folders:",
            )
            .size(12.5)
            .color(TEXT_MUTED),
        );
        ui.add_space(12.0);

        egui::Frame::none()
            .fill(OBSIDIAN_BG)
            .rounding(Rounding::same(12.0))
            .inner_margin(egui::Margin::same(14.0))
            .show(ui, |ui| {
                ui.set_min_width(ui.available_width());
                repo_tree_row(ui, "vault_meta.json", "KDF salt & encrypted canary", SYNC_CYAN);
                ui.add_space(8.0);
                repo_tree_row(
                    ui,
                    "accounts/",
                    &format!("{account_count} encrypted .enc file(s)"),
                    VAULT_EMERALD,
                );
                ui.add_space(8.0);
                repo_tree_row(
                    ui,
                    "notes/",
                    &format!("{note_count} encrypted .enc file(s)"),
                    NOTE_VIOLET,
                );
                ui.add_space(8.0);
                repo_tree_row(
                    ui,
                    "files/",
                    &format!("{file_count} encrypted .enc file(s)"),
                    FILE_BLUE,
                );
            });
    });

    ui.add_space(14.0);

    // 4) Exact Android Collapsible Advanced Settings Card (OAuth Client ID + Manual Repo/PAT)
    obsidian_card_frame().show(ui, |ui| {
        ui.set_min_width(ui.available_width());
        let header_resp = ui
            .horizontal(|ui| {
                draw_icon(ui, MaterialIcon::Tune, 20.0, SYNC_CYAN);
                ui.add_space(8.0);
                ui.vertical(|ui| {
                    ui.label(
                        egui::RichText::new("Advanced / Manual Settings")
                            .font(display_font(16.0))
                            .strong()
                            .color(TEXT_CHALK),
                    );
                    ui.label(
                        egui::RichText::new(
                            "Configure OAuth Client ID or custom Repository & PAT",
                        )
                        .size(12.0)
                        .color(TEXT_MUTED),
                    );
                });
                ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                    let chevron = if app.show_advanced_sync {
                        MaterialIcon::ChevronUp
                    } else {
                        MaterialIcon::ChevronDown
                    };
                    if ghost_icon_button(ui, chevron, TEXT_MUTED, "Toggle advanced settings")
                        .clicked()
                    {
                        app.show_advanced_sync = !app.show_advanced_sync;
                    }
                });
            })
            .response;

        if header_resp.interact(Sense::click()).clicked() {
            app.show_advanced_sync = !app.show_advanced_sync;
        }

        if app.show_advanced_sync {
            ui.add_space(14.0);
            render_advanced_sync_form(app, ctx, ui);
        }
    });

    ui.add_space(16.0);

    // 5) Exact Android Sync Activity Log Cards
    ui.label(
        egui::RichText::new("Sync Activity Log")
            .size(13.0)
            .strong()
            .color(TEXT_MUTED),
    );
    ui.add_space(8.0);

    if app.sync_logs.is_empty() {
        egui::Frame::none()
            .fill(OBSIDIAN_SURFACE)
            .stroke(Stroke::new(1.0_f32, OBSIDIAN_OUTLINE))
            .rounding(Rounding::same(12.0))
            .inner_margin(egui::Margin::same(12.0))
            .show(ui, |ui| {
                ui.set_min_width(ui.available_width());
                ui.label(
                    egui::RichText::new("No sync operations recorded in this session yet.")
                        .size(12.5)
                        .color(TEXT_SUBTLE),
                );
            });
    } else {
        for entry in &app.sync_logs {
            egui::Frame::none()
                .fill(OBSIDIAN_SURFACE)
                .stroke(Stroke::new(1.0_f32, OBSIDIAN_OUTLINE))
                .rounding(Rounding::same(12.0))
                .inner_margin(egui::Margin::same(12.0))
                .show(ui, |ui| {
                    ui.set_min_width(ui.available_width());
                    ui.horizontal(|ui| {
                        ui.label(
                            egui::RichText::new(&entry.action)
                                .monospace()
                                .size(11.0)
                                .strong()
                                .color(if entry.is_error {
                                    DANGER_CRIMSON
                                } else {
                                    SYNC_CYAN
                                }),
                        );
                        ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                            ui.label(
                                egui::RichText::new(format_timestamp(entry.timestamp))
                                    .monospace()
                                    .size(11.0)
                                    .color(TEXT_MUTED),
                            );
                        });
                    });
                    ui.add_space(4.0);
                    ui.label(
                        egui::RichText::new(&entry.detail)
                            .size(12.5)
                            .color(TEXT_CHALK),
                    );
                });
            ui.add_space(8.0);
        }
    }

    ui.add_space(24.0);
}

fn render_connected_sync_card(
    app: &mut ObsidianDesktopApp,
    ctx: &egui::Context,
    ui: &mut egui::Ui,
) {
    let auth_label = match app.github_config.auth_method {
        Some(GitHubAuthMethod::OauthAuto) => "GitHub Account (Auto-Repo)",
        _ => "Manual Repository / PAT",
    };
    let branch_name = if app.github_config.branch.trim().is_empty() {
        "main"
    } else {
        app.github_config.branch.trim()
    };

    ui.horizontal(|ui| {
        draw_icon(ui, MaterialIcon::CheckCircle, 22.0, VAULT_EMERALD);
        ui.add_space(8.0);
        ui.vertical(|ui| {
            ui.label(
                egui::RichText::new(format!(
                    "@{}/{}",
                    app.github_config.owner.trim(),
                    app.github_config.repo.trim()
                ))
                .monospace()
                .size(15.5)
                .strong()
                .color(TEXT_CHALK),
            );
            ui.label(
                egui::RichText::new(format!("{auth_label} · branch: {branch_name}"))
                    .size(12.0)
                    .color(TEXT_MUTED),
            );
            ui.label(
                egui::RichText::new(format!(
                    "Last sync: {}",
                    format_timestamp(app.github_config.last_sync_epoch_ms)
                ))
                .size(12.0)
                .color(TEXT_MUTED),
            );
        });

        ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
            if inline_logout_button(ui, !app.is_busy).clicked() {
                app.active_modal = ActiveModal::ConfirmLogout;
            }
        });
    });

    if !app.github_config.last_sync_summary.is_empty() {
        ui.add_space(8.0);
        ui.label(
            egui::RichText::new(&app.github_config.last_sync_summary)
                .size(11.5)
                .color(SYNC_CYAN),
        );
    }

    ui.add_space(14.0);

    // Exact Android Pending Changes Strip (#0B0E14 rounded-12 with 3 columns)
    egui::Frame::none()
        .fill(OBSIDIAN_BG)
        .rounding(Rounding::same(12.0))
        .inner_margin(egui::Margin::symmetric(12.0, 10.0))
        .show(ui, |ui| {
            ui.set_min_width(ui.available_width());
            let col_w = ui.available_width() / 3.0;
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = 0.0;
                pending_metric(ui, col_w, "To Push", app.pending_counts.to_push, WARNING_AMBER);
                pending_metric(
                    ui,
                    col_w,
                    "To Delete",
                    app.pending_counts.to_delete,
                    DANGER_CRIMSON,
                );
                pending_metric(
                    ui,
                    col_w,
                    "Conflicts",
                    app.pending_counts.conflicts,
                    DANGER_CRIMSON,
                );
            });
        });

    if app.is_busy {
        ui.add_space(12.0);
        let (bar_rect, _) =
            ui.allocate_exact_size(Vec2::new(ui.available_width(), 4.0), Sense::hover());
        ui.painter()
            .rect_filled(bar_rect, Rounding::same(999.0), OBSIDIAN_SURFACE_HIGHEST);
        let t = (ui.input(|i| i.time) as f32 * 0.9).fract();
        let seg_w = bar_rect.width() * 0.35;
        let x0 = bar_rect.left() + t * (bar_rect.width() - seg_w);
        ui.painter().rect_filled(
            Rect::from_min_size(Pos2::new(x0, bar_rect.top()), Vec2::new(seg_w, 4.0)),
            Rounding::same(999.0),
            SYNC_CYAN,
        );
        ui.ctx().request_repaint();
        ui.add_space(6.0);
        ui.label(
            egui::RichText::new(&app.busy_message)
                .size(11.5)
                .color(SYNC_CYAN),
        );
    }

    ui.add_space(16.0);

    // Side-by-side Pull & Push 50px buttons
    ui.horizontal(|ui| {
        let gap = 10.0;
        let half_w = (ui.available_width() - gap) * 0.5;
        if action_button_with_icon(
            ui,
            "Pull",
            MaterialIcon::CloudDownload,
            half_w,
            50.0,
            OBSIDIAN_SURFACE,
            with_alpha(SYNC_CYAN, 165),
            SYNC_CYAN,
            !app.is_busy,
        )
        .clicked()
        {
            app.action_sync_pull(ctx);
        }

        ui.add_space(gap);

        if action_button_with_icon(
            ui,
            "Push",
            MaterialIcon::CloudUpload,
            half_w,
            50.0,
            VAULT_EMERALD,
            Color32::TRANSPARENT,
            ON_PRIMARY,
            !app.is_busy,
        )
        .clicked()
        {
            app.action_sync_push(ctx);
        }
    });

    ui.add_space(10.0);

    // Full-width Show Encrypted Login QR outlined emerald button
    let full_w = ui.available_width();
    if action_button_with_icon(
        ui,
        "Show Encrypted Login QR",
        MaterialIcon::QrCode,
        full_w,
        46.0,
        OBSIDIAN_SURFACE,
        with_alpha(VAULT_EMERALD, 140),
        VAULT_EMERALD,
        !app.is_busy,
    )
    .clicked()
    {
        app.action_generate_login_qr(ctx);
    }
}

fn render_disconnected_sync_card(
    app: &mut ObsidianDesktopApp,
    ctx: &egui::Context,
    ui: &mut egui::Ui,
) {
    let device_state = app.device_auth.clone();
    match device_state {
        DeviceAuthState::Idle | DeviceAuthState::Error(_) => {
            ui.horizontal(|ui| {
                draw_icon(ui, MaterialIcon::CloudSync, 22.0, SYNC_CYAN);
                ui.add_space(8.0);
                ui.vertical(|ui| {
                    ui.label(
                        egui::RichText::new("Connect GitHub Cloud Vault")
                            .font(display_font(17.0))
                            .strong()
                            .color(TEXT_CHALK),
                    );
                    ui.label(
                        egui::RichText::new(format!(
                            "Sign in with your GitHub account — private repo '{DEFAULT_VAULT_REPO}' is created automatically."
                        ))
                        .size(12.5)
                        .color(TEXT_MUTED),
                    );
                });
            });

            if let DeviceAuthState::Error(err) = device_state {
                ui.add_space(10.0);
                ui.label(
                    egui::RichText::new(&err)
                        .size(12.5)
                        .color(DANGER_CRIMSON),
                );
                if err.to_lowercase().contains("client id") && !app.show_advanced_sync {
                    ui.add_space(4.0);
                    if ui
                        .add(
                            egui::Button::new(
                                egui::RichText::new("Open Advanced Settings to set Client ID")
                                    .size(12.0)
                                    .color(SYNC_CYAN),
                            )
                            .frame(false),
                        )
                        .clicked()
                    {
                        app.show_advanced_sync = true;
                    }
                }
            }

            ui.add_space(16.0);
            let full_w = ui.available_width();
            if action_button_with_icon(
                ui,
                "Sign in with GitHub (Auto-Repo)",
                MaterialIcon::CloudSync,
                full_w,
                50.0,
                VAULT_EMERALD,
                Color32::TRANSPARENT,
                ON_PRIMARY,
                !app.is_busy,
            )
            .clicked()
            {
                app.action_start_github_oauth(ctx, true);
            }
        }
        DeviceAuthState::RequestingCode => {
            ui.horizontal(|ui| {
                ui.spinner();
                ui.vertical(|ui| {
                    ui.label(
                        egui::RichText::new("Connecting to GitHub…")
                            .strong()
                            .color(TEXT_CHALK),
                    );
                    ui.label(
                        egui::RichText::new("Requesting Device Flow verification code.")
                            .size(12.0)
                            .color(TEXT_MUTED),
                    );
                });
            });
            ui.add_space(10.0);
            if ui.add(secondary_button("Cancel")).clicked() {
                app.cancel_oauth_flow();
            }
        }
        DeviceAuthState::WaitingForUser {
            challenge,
            interval_secs,
        } => {
            render_device_waiting_panel(app, ctx, ui, &challenge, interval_secs);
        }
        DeviceAuthState::ProvisioningRepo => {
            ui.horizontal(|ui| {
                ui.spinner();
                ui.vertical(|ui| {
                    ui.label(
                        egui::RichText::new("Setting up Auto-Repo…")
                            .strong()
                            .color(TEXT_CHALK),
                    );
                    ui.label(
                        egui::RichText::new(format!(
                            "Fetching your GitHub username and preparing private repository '{DEFAULT_VAULT_REPO}'."
                        ))
                        .size(12.0)
                        .color(TEXT_MUTED),
                    );
                });
            });
        }
        DeviceAuthState::ReadyForMasterPassword { .. } => {}
    }
}

fn render_advanced_sync_form(
    app: &mut ObsidianDesktopApp,
    ctx: &egui::Context,
    ui: &mut egui::Ui,
) {
    // 1) OAuth Client ID Override
    ui.label(
        egui::RichText::new("GitHub OAuth Device Flow Client ID")
            .size(13.0)
            .strong()
            .color(SYNC_CYAN),
    );
    ui.add_space(4.0);
    let client_id_status = if !app.github_config.custom_oauth_client_id.trim().is_empty() {
        "Using custom Client ID saved on this PC."
    } else if !built_in_github_oauth_client_id().is_empty() {
        "Using built-in GITHUB_OAUTH_CLIENT_ID from build configuration. Enter a value below to override."
    } else {
        "Not set at build time. Create a GitHub OAuth App (Device Flow enabled) and paste its Client ID below."
    };
    ui.label(
        egui::RichText::new(client_id_status)
            .size(12.0)
            .color(TEXT_MUTED),
    );
    ui.add_space(8.0);
    ui.horizontal(|ui| {
        let input_w = (ui.available_width() - 84.0).max(160.0);
        ui.add_sized(
            Vec2::new(input_w, 40.0),
            egui::TextEdit::singleline(&mut app.custom_oauth_client_id_input)
                .font(egui::TextStyle::Monospace)
                .hint_text("Ov23li…"),
        );
        if ui
            .add_sized(Vec2::new(76.0, 40.0), secondary_button("Save"))
            .clicked()
        {
            if let Ok(svc) = app.service.lock() {
                let _ = svc.save_custom_oauth_client_id(&app.custom_oauth_client_id_input);
            }
            app.refresh_snapshot();
            app.show_toast("OAuth Client ID saved.", false);
        }
    });

    ui.add_space(14.0);
    paint_horizontal_divider(ui);
    ui.add_space(14.0);

    // 2) Manual Repository & PAT Configuration
    ui.label(
        egui::RichText::new("Manual Repository & PAT Configuration")
            .size(13.0)
            .strong()
            .color(SYNC_CYAN),
    );
    ui.add_space(8.0);
    egui::Frame::none()
        .fill(OBSIDIAN_SURFACE_ELEVATED)
        .rounding(Rounding::same(12.0))
        .inner_margin(egui::Margin::same(12.0))
        .show(ui, |ui| {
            ui.set_min_width(ui.available_width());
            ui.horizontal(|ui| {
                draw_icon(ui, MaterialIcon::Security, 18.0, VAULT_EMERALD);
                ui.add_space(6.0);
                #[cfg(windows)]
                let store_note = "Optional power-user mode: connect a custom private repository with a Fine-Grained PAT ('Contents: Read and write'). Your token is sealed with Windows DPAPI.";
                #[cfg(not(windows))]
                let store_note = "Optional power-user mode: connect a custom private repository with a Fine-Grained PAT ('Contents: Read and write'). Your token is stored in local protected storage.";
                ui.label(
                    egui::RichText::new(store_note)
                        .size(12.0)
                        .color(TEXT_MUTED),
                );
            });
        });

    ui.add_space(12.0);
    ui.label(egui::RichText::new("GitHub Username / Owner").size(12.0).color(TEXT_MUTED));
    ui.add_space(3.0);
    ui.add_sized(
        Vec2::new(ui.available_width(), 40.0),
        egui::TextEdit::singleline(&mut app.manual_owner).hint_text("octocat"),
    );

    ui.add_space(10.0);
    ui.horizontal(|ui| {
        let gap = 10.0;
        let total = ui.available_width() - gap;
        let repo_w = total * 0.64;
        let branch_w = total * 0.36;
        ui.vertical(|ui| {
            ui.label(egui::RichText::new("Repository Name").size(12.0).color(TEXT_MUTED));
            ui.add_space(3.0);
            ui.add_sized(
                Vec2::new(repo_w, 40.0),
                egui::TextEdit::singleline(&mut app.manual_repo).hint_text(DEFAULT_VAULT_REPO),
            );
        });
        ui.add_space(gap);
        ui.vertical(|ui| {
            ui.label(egui::RichText::new("Branch").size(12.0).color(TEXT_MUTED));
            ui.add_space(3.0);
            ui.add_sized(
                Vec2::new(branch_w, 40.0),
                egui::TextEdit::singleline(&mut app.manual_branch).hint_text("main"),
            );
        });
    });

    ui.add_space(10.0);
    let pat_label = if app.github_config.has_token {
        "Personal Access Token (Saved — enter to replace)"
    } else {
        "Personal Access Token (PAT)"
    };
    ui.label(egui::RichText::new(pat_label).size(12.0).color(TEXT_MUTED));
    ui.add_space(3.0);
    ui.horizontal(|ui| {
        let input_w = (ui.available_width() - 42.0).max(160.0);
        ui.add_sized(
            Vec2::new(input_w, 40.0),
            egui::TextEdit::singleline(&mut app.manual_pat)
                .font(egui::TextStyle::Monospace)
                .password(!app.show_manual_pat)
                .hint_text("github_pat_…"),
        );
        if ghost_icon_button(
            ui,
            MaterialIcon::Visibility,
            if app.show_manual_pat {
                VAULT_EMERALD
            } else {
                TEXT_MUTED
            },
            if app.show_manual_pat {
                "Hide token"
            } else {
                "Show token"
            },
        )
        .clicked()
        {
            app.show_manual_pat = !app.show_manual_pat;
        }
    });

    if let Some((msg, ok)) = &app.sync_connection_status {
        ui.add_space(8.0);
        ui.label(
            egui::RichText::new(msg)
                .size(12.0)
                .color(if *ok { VAULT_EMERALD } else { DANGER_CRIMSON }),
        );
    }

    ui.add_space(14.0);
    ui.horizontal(|ui| {
        let gap = 10.0;
        let half_w = (ui.available_width() - gap) * 0.5;
        if action_button_with_icon(
            ui,
            "Test Connection",
            MaterialIcon::CloudSync,
            half_w,
            46.0,
            OBSIDIAN_SURFACE,
            OBSIDIAN_OUTLINE,
            TEXT_CHALK,
            !app.is_busy,
        )
        .clicked()
        {
            app.action_test_github_connection(ctx);
        }

        ui.add_space(gap);

        if action_button_with_icon(
            ui,
            "Save Config",
            MaterialIcon::CheckCircle,
            half_w,
            46.0,
            VAULT_EMERALD,
            Color32::TRANSPARENT,
            ON_PRIMARY,
            !app.is_busy,
        )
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
                        "Manual GitHub repo & token saved securely.",
                        false,
                    );
                    app.show_toast("GitHub configuration saved securely.", false);
                }
                Err(e) => app.show_toast(e, true),
            }
        }
    });
}

fn pending_metric(ui: &mut egui::Ui, width: f32, label: &str, count: usize, accent: Color32) {
    ui.allocate_ui_with_layout(
        Vec2::new(width, 46.0),
        egui::Layout::top_down(egui::Align::Center),
        |ui| {
            ui.label(
                egui::RichText::new(count.to_string())
                    .monospace()
                    .size(20.0)
                    .strong()
                    .color(if count > 0 { accent } else { TEXT_MUTED }),
            );
            ui.label(egui::RichText::new(label).size(11.0).color(TEXT_MUTED));
        },
    );
}

fn repo_tree_row(ui: &mut egui::Ui, path: &str, description: &str, accent: Color32) {
    ui.horizontal(|ui| {
        draw_icon(ui, MaterialIcon::FolderZip, 15.5, accent);
        ui.add_space(6.0);
        ui.allocate_ui_with_layout(
            Vec2::new(136.0, 18.0),
            egui::Layout::left_to_right(egui::Align::Center),
            |ui| {
                ui.label(
                    egui::RichText::new(path)
                        .monospace()
                        .size(12.5)
                        .strong()
                        .color(accent),
                );
            },
        );
        ui.label(
            egui::RichText::new(description)
                .size(12.5)
                .color(TEXT_MUTED),
        );
    });
}

fn inline_logout_button(ui: &mut egui::Ui, enabled: bool) -> egui::Response {
    let sense = if enabled { Sense::click() } else { Sense::hover() };
    let (rect, response) = ui.allocate_exact_size(Vec2::new(82.0, 32.0), sense);
    if enabled && response.hovered() {
        ui.painter().rect_filled(
            rect,
            Rounding::same(10.0),
            with_alpha(DANGER_CRIMSON, 30),
        );
    }
    let fg = if enabled { DANGER_CRIMSON } else { TEXT_SUBTLE };
    let icon_rect = Rect::from_center_size(
        Pos2::new(rect.left() + 16.0, rect.center().y),
        Vec2::splat(15.0),
    );
    paint_icon_in_rect(ui.painter(), MaterialIcon::Logout, icon_rect, fg);
    let galley = ui.painter().layout_no_wrap(
        "Logout".to_string(),
        egui::FontId::proportional(12.5),
        fg,
    );
    ui.painter().galley(
        Pos2::new(rect.left() + 28.0, rect.center().y - galley.size().y * 0.5),
        galley,
        fg,
    );
    response
}

fn paint_horizontal_divider(ui: &mut egui::Ui) {
    let (rect, _) = ui.allocate_exact_size(Vec2::new(ui.available_width(), 1.0), Sense::hover());
    ui.painter().rect_filled(rect, Rounding::ZERO, OBSIDIAN_OUTLINE);
}
