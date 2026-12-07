use crate::app::{ActiveModal, ObsidianDesktopApp};
use crate::theme::{
    action_button_with_icon, display_font, filter_chip, obsidian_card_frame, status_pill,
    with_alpha, DANGER_CRIMSON, OBSIDIAN_OUTLINE, OBSIDIAN_SURFACE, OBSIDIAN_SURFACE_HIGHEST,
    SYNC_CYAN, TEXT_CHALK, TEXT_MUTED, TEXT_SUBTLE, VAULT_EMERALD, WARNING_AMBER,
};
use crate::ui::icons::{draw_icon, MaterialIcon};
use eframe::egui::{self, Color32, Rounding, Sense, Vec2};

pub fn render_security_screen(app: &mut ObsidianDesktopApp, ctx: &egui::Context, ui: &mut egui::Ui) {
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
                        render_security_column(app, ctx, ui);
                    },
                );
            });
        });
}

fn render_security_column(app: &mut ObsidianDesktopApp, ctx: &egui::Context, ui: &mut egui::Ui) {
    // 1) Exact Android Header
    ui.label(
        egui::RichText::new("Security")
            .font(display_font(26.0))
            .strong()
            .color(TEXT_CHALK),
    );
    ui.add_space(4.0);
    #[cfg(windows)]
    status_pill(
        ui,
        "RUST CORE · WINDOWS DPAPI · ZERO-KNOWLEDGE",
        VAULT_EMERALD,
    );
    #[cfg(not(windows))]
    status_pill(
        ui,
        "RUST CORE · OS PROTECTED · ZERO-KNOWLEDGE",
        VAULT_EMERALD,
    );
    ui.add_space(14.0);

    // 2) Access & Protection Card (matching Android SecurityScreen)
    obsidian_card_frame().show(ui, |ui| {
        ui.set_min_width(ui.available_width());
        ui.label(
            egui::RichText::new("Access & Protection")
                .font(display_font(17.0))
                .strong()
                .color(TEXT_CHALK),
        );
        ui.add_space(12.0);

        // OS Token Protection row
        ui.horizontal(|ui| {
            draw_icon(ui, MaterialIcon::Security, 22.0, VAULT_EMERALD);
            ui.add_space(10.0);
            ui.vertical(|ui| {
                #[cfg(windows)]
                let (title, subtitle) = (
                    "Windows DPAPI Token Sealing",
                    "GitHub OAuth & PAT tokens sealed per-user by Windows CryptProtectData",
                );
                #[cfg(not(windows))]
                let (title, subtitle) = (
                    "OS Protected Token Storage",
                    "GitHub OAuth & PAT credentials stored with restricted user-only permissions",
                );
                ui.label(egui::RichText::new(title).size(14.0).strong().color(TEXT_CHALK));
                ui.label(egui::RichText::new(subtitle).size(12.0).color(TEXT_MUTED));
            });
            ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                status_pill(ui, "ACTIVE", VAULT_EMERALD);
            });
        });

        ui.add_space(12.0);
        paint_horizontal_divider(ui);
        ui.add_space(12.0);

        // Zeroizing RAM Guard row
        ui.horizontal(|ui| {
            draw_icon(ui, MaterialIcon::Shield, 22.0, SYNC_CYAN);
            ui.add_space(10.0);
            ui.vertical(|ui| {
                ui.label(
                    egui::RichText::new("Zeroizing RAM Session Key")
                        .size(14.0)
                        .strong()
                        .color(TEXT_CHALK),
                );
                ui.label(
                    egui::RichText::new(
                        "Wipes the 256-bit Master Key from RAM immediately on lock, logout, or exit",
                    )
                    .size(12.0)
                    .color(TEXT_MUTED),
                );
            });
            ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                status_pill(ui, "ZEROIZE", SYNC_CYAN);
            });
        });

        ui.add_space(12.0);
        paint_horizontal_divider(ui);
        ui.add_space(12.0);

        // Auto-Lock Timeout row + FilterChips
        ui.horizontal(|ui| {
            draw_icon(ui, MaterialIcon::Timer, 22.0, WARNING_AMBER);
            ui.add_space(10.0);
            ui.vertical(|ui| {
                ui.label(
                    egui::RichText::new("Auto-Lock Idle Timeout")
                        .size(14.0)
                        .strong()
                        .color(TEXT_CHALK),
                );
                ui.label(
                    egui::RichText::new(
                        "Clears AES-256 session key from RAM after desktop inactivity",
                    )
                    .size(12.0)
                    .color(TEXT_MUTED),
                );
            });
        });

        ui.add_space(10.0);
        let options: [(u32, &str); 5] = [
            (1, "1 min"),
            (5, "5 min"),
            (15, "15 min"),
            (30, "30 min"),
            (0, "Never"),
        ];
        ui.horizontal_wrapped(|ui| {
            ui.spacing_mut().item_spacing.x = 8.0;
            for (mins, label) in options {
                let selected = app.security_settings.auto_lock_minutes == mins;
                if filter_chip(ui, label, selected).clicked() {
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

    ui.add_space(14.0);

    // 3) Cryptographic Specification Card (Exact Android SpecRow table)
    obsidian_card_frame().show(ui, |ui| {
        ui.set_min_width(ui.available_width());
        ui.horizontal(|ui| {
            draw_icon(ui, MaterialIcon::Security, 20.0, VAULT_EMERALD);
            ui.add_space(8.0);
            ui.label(
                egui::RichText::new("Cryptographic Specification")
                    .font(display_font(17.0))
                    .strong()
                    .color(TEXT_CHALK),
            );
        });
        ui.add_space(12.0);

        let engine_banner = obsidian_core::engine_version_banner();
        spec_row(ui, "Crypto Engine", &engine_banner);
        spec_row(ui, "Cipher Suite", "AES-256-GCM (NoPadding)");
        spec_row(ui, "Authentication Tag", "128-bit GMAC Integrity");
        spec_row(ui, "Nonce / IV", "Unique 96-bit OS CSPRNG per write");
        spec_row(ui, "Key Derivation", "PBKDF2WithHmacSHA256 (210,000 iter)");
        spec_row(ui, "RAM Key Hygiene", "Zeroize-on-Drop 256-bit Key");
        spec_row(ui, "Local Storage", "Encrypted SQLite Blobs (Zero Plaintext)");
        #[cfg(windows)]
        spec_row(ui, "Token Protection", "Windows DPAPI (CurrentUser)");
        #[cfg(not(windows))]
        spec_row(ui, "Token Protection", "Protected User AppData Store");

        let cache_dir = app
            .service
            .lock()
            .map(|s| s.data_dir().display().to_string())
            .unwrap_or_default();
        if !cache_dir.is_empty() {
            ui.add_space(10.0);
            paint_horizontal_divider(ui);
            ui.add_space(8.0);
            ui.label(
                egui::RichText::new(format!("Local cache: {cache_dir}"))
                    .monospace()
                    .size(11.0)
                    .color(TEXT_SUBTLE),
            );
        }
    });

    ui.add_space(14.0);

    // 4) Stacked Full-Width 50px Action Buttons (Exact Android Order & Visual Hierarchy)
    let full_w = ui.available_width();
    let is_configured = app.github_config.is_configured();

    let qr_label = if is_configured {
        "Show Encrypted Login QR"
    } else {
        "Login QR (Connect GitHub in Sync Tab)"
    };
    if action_button_with_icon(
        ui,
        qr_label,
        MaterialIcon::QrCode,
        full_w,
        50.0,
        OBSIDIAN_SURFACE,
        OBSIDIAN_OUTLINE,
        if is_configured { TEXT_CHALK } else { TEXT_SUBTLE },
        is_configured && !app.is_busy,
    )
    .clicked()
    {
        app.action_generate_login_qr(ctx);
    }

    ui.add_space(10.0);

    if action_button_with_icon(
        ui,
        "Change Master Password",
        MaterialIcon::Password,
        full_w,
        50.0,
        OBSIDIAN_SURFACE,
        OBSIDIAN_OUTLINE,
        TEXT_CHALK,
        !app.is_busy,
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

    ui.add_space(10.0);

    if action_button_with_icon(
        ui,
        "Lock Vault Now",
        MaterialIcon::Lock,
        full_w,
        50.0,
        OBSIDIAN_SURFACE_HIGHEST,
        Color32::TRANSPARENT,
        TEXT_CHALK,
        true,
    )
    .clicked()
    {
        app.lock_vault_now();
    }

    ui.add_space(10.0);

    if action_button_with_icon(
        ui,
        "Logout Account & Repository",
        MaterialIcon::Logout,
        full_w,
        50.0,
        OBSIDIAN_SURFACE,
        with_alpha(DANGER_CRIMSON, 165),
        DANGER_CRIMSON,
        !app.is_busy,
    )
    .clicked()
    {
        app.active_modal = ActiveModal::ConfirmLogout;
    }

    ui.add_space(24.0);
}

fn spec_row(ui: &mut egui::Ui, label: &str, value: &str) {
    ui.horizontal(|ui| {
        ui.label(egui::RichText::new(label).size(12.5).color(TEXT_MUTED));
        ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
            ui.label(
                egui::RichText::new(value)
                    .monospace()
                    .size(11.5)
                    .color(TEXT_CHALK),
            );
        });
    });
    ui.add_space(4.0);
}

fn paint_horizontal_divider(ui: &mut egui::Ui) {
    let (rect, _) = ui.allocate_exact_size(Vec2::new(ui.available_width(), 1.0), Sense::hover());
    ui.painter().rect_filled(rect, Rounding::ZERO, OBSIDIAN_OUTLINE);
}
