use crate::app::{ActiveModal, ObsidianDesktopApp};
use crate::theme::{
    card_frame, danger_button, primary_button, secondary_button, status_pill, SYNC_CYAN,
    TEXT_CHALK, TEXT_MUTED, VAULT_EMERALD,
};
use eframe::egui::{self, Vec2};

pub fn render_security_screen(app: &mut ObsidianDesktopApp, ctx: &egui::Context, ui: &mut egui::Ui) {
    ui.label(
        egui::RichText::new("Security & Vault Controls")
            .size(24.0)
            .strong()
            .color(TEXT_CHALK),
    );
    ui.label(
        egui::RichText::new(
            "Pure Rust zeroizing cryptography, Windows DPAPI token protection, and session security.",
        )
        .size(12.5)
        .color(TEXT_MUTED),
    );
    ui.add_space(14.0);

    egui::ScrollArea::vertical()
        .auto_shrink([false, false])
        .show(ui, |ui| {
            let max_w = ui.available_width().min(720.0);
            ui.allocate_ui_with_layout(
                Vec2::new(max_w, 0.0),
                egui::Layout::top_down(egui::Align::LEFT),
                |ui| {
                    // 1) Cryptographic Specification Card
                    card_frame().show(ui, |ui| {
                        ui.set_min_width(ui.available_width());
                        ui.label(
                            egui::RichText::new("Cryptographic Architecture")
                                .size(16.0)
                                .strong()
                                .color(TEXT_CHALK),
                        );
                        ui.add_space(8.0);
                        ui.horizontal_wrapped(|ui| {
                            status_pill(ui, "AES-256-GCM", VAULT_EMERALD);
                            status_pill(ui, "PBKDF2-SHA256 · 210,000 ITERS", SYNC_CYAN);
                            status_pill(ui, "ZEROIZING RAM KEY", VAULT_EMERALD);
                            #[cfg(windows)]
                            status_pill(ui, "WINDOWS DPAPI TOKEN STORE", SYNC_CYAN);
                        });
                        ui.add_space(8.0);
                        ui.label(
                            egui::RichText::new(format!(
                                "Local encrypted cache: {}",
                                app.service
                                    .lock()
                                    .map(|s| s.data_dir().display().to_string())
                                    .unwrap_or_default()
                            ))
                            .monospace()
                            .size(11.5)
                            .color(TEXT_MUTED),
                        );
                    });

                    ui.add_space(12.0);

                    // 2) Auto-Lock Timeout Card
                    card_frame().show(ui, |ui| {
                        ui.set_min_width(ui.available_width());
                        ui.label(
                            egui::RichText::new("Auto-Lock Idle Timeout")
                                .size(16.0)
                                .strong()
                                .color(TEXT_CHALK),
                        );
                        ui.label(
                            egui::RichText::new(
                                "Automatically wipes the Master Key from RAM when the desktop app is idle.",
                            )
                            .size(12.5)
                            .color(TEXT_MUTED),
                        );
                        ui.add_space(10.0);

                        let options: [(u32, &str); 5] = [
                            (1, "1 min"),
                            (5, "5 min"),
                            (15, "15 min"),
                            (30, "30 min"),
                            (0, "Never"),
                        ];
                        ui.horizontal_wrapped(|ui| {
                            for (mins, label) in options {
                                let selected = app.security_settings.auto_lock_minutes == mins;
                                let btn = if selected {
                                    primary_button(label)
                                } else {
                                    secondary_button(label)
                                };
                                if ui.add(btn).clicked() {
                                    if let Ok(svc) = app.service.lock() {
                                        let _ = svc.set_auto_lock_minutes(mins);
                                    }
                                    app.refresh_snapshot();
                                    app.show_toast(
                                        if mins == 0 {
                                            "Auto-lock disabled.".into()
                                        } else {
                                            format!("Auto-lock set to {mins} minute(s).")
                                        },
                                        false,
                                    );
                                }
                            }
                        });
                    });

                    ui.add_space(12.0);

                    // 3) Master Password & Cross-Device Login QR Card
                    card_frame().show(ui, |ui| {
                        ui.set_min_width(ui.available_width());
                        ui.label(
                            egui::RichText::new("Credentials & Cross-Device Transfer")
                                .size(16.0)
                                .strong()
                                .color(TEXT_CHALK),
                        );
                        ui.add_space(10.0);
                        ui.horizontal_wrapped(|ui| {
                            if ui
                                .add_enabled(
                                    !app.is_busy,
                                    secondary_button("Change Master Password"),
                                )
                                .clicked()
                            {
                                app.active_modal = ActiveModal::ChangeMasterPassword {
                                    current: String::new(),
                                    next: String::new(),
                                    confirm: String::new(),
                                    error: None,
                                };
                            }
                            if app.github_config.is_configured()
                                && ui
                                    .add_enabled(
                                        !app.is_busy,
                                        primary_button("Show Encrypted Login QR"),
                                    )
                                    .clicked()
                            {
                                app.action_generate_login_qr(ctx);
                            }
                        });
                    });

                    ui.add_space(12.0);

                    // 4) Session Actions Card
                    card_frame().show(ui, |ui| {
                        ui.set_min_width(ui.available_width());
                        ui.label(
                            egui::RichText::new("Session & Account Controls")
                                .size(16.0)
                                .strong()
                                .color(TEXT_CHALK),
                        );
                        ui.add_space(10.0);
                        ui.horizontal_wrapped(|ui| {
                            if ui.add(secondary_button("Lock Vault Now")).clicked() {
                                app.lock_vault_now();
                            }
                            if ui
                                .add(danger_button("Logout Account & Repository"))
                                .clicked()
                            {
                                app.active_modal = ActiveModal::ConfirmLogout;
                            }
                        });
                    });
                },
            );
        });
}
