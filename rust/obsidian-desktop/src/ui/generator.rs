use crate::app::{MainTab, ObsidianDesktopApp};
use crate::theme::{
    action_button_with_icon, display_font, ghost_icon_button, material_switch, obsidian_card_frame,
    obsidian_card_frame_tinted, password_strength_meter, status_pill, with_alpha, OBSIDIAN_BG,
    OBSIDIAN_OUTLINE, OBSIDIAN_SURFACE, ON_PRIMARY, SYNC_CYAN, TEXT_CHALK, TEXT_MUTED,
    VAULT_EMERALD,
};
use crate::ui::icons::MaterialIcon;
use eframe::egui::{self, Color32, Rounding, Stroke, Vec2};

pub fn render_generator(app: &mut ObsidianDesktopApp, ctx: &egui::Context, ui: &mut egui::Ui) {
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
                        render_generator_column(app, ctx, ui);
                    },
                );
            });
        });
}

fn render_generator_column(app: &mut ObsidianDesktopApp, ctx: &egui::Context, ui: &mut egui::Ui) {
    // 1) Exact Android Header
    ui.label(
        egui::RichText::new("Password Generator")
            .font(display_font(26.0))
            .strong()
            .color(TEXT_CHALK),
    );
    ui.add_space(4.0);
    status_pill(ui, "RUST OS CSPRNG", VAULT_EMERALD);
    ui.add_space(14.0);

    // 2) Exact Android Output Card (emerald border, dark #0B0E14 mono box + Refresh icon, Strength meter, 2 side-by-side buttons)
    obsidian_card_frame_tinted(OBSIDIAN_SURFACE, with_alpha(VAULT_EMERALD, 115)).show(ui, |ui| {
        ui.set_min_width(ui.available_width());

        ui.horizontal(|ui| {
            let box_w = (ui.available_width() - 44.0).max(160.0);
            egui::Frame::none()
                .fill(OBSIDIAN_BG)
                .rounding(Rounding::same(12.0))
                .inner_margin(egui::Margin::same(14.0))
                .show(ui, |ui| {
                    ui.set_min_width(box_w - 28.0);
                    ui.label(
                        egui::RichText::new(&app.generator.current)
                            .monospace()
                            .size(19.0)
                            .strong()
                            .color(VAULT_EMERALD),
                    );
                });

            if ghost_icon_button(ui, MaterialIcon::Refresh, SYNC_CYAN, "Regenerate password")
                .clicked()
            {
                app.generator.regenerate();
            }
        });

        ui.add_space(8.0);
        password_strength_meter(ui, &app.generator.current);
        ui.add_space(16.0);

        ui.horizontal(|ui| {
            let total_w = ui.available_width();
            let gap = 10.0;
            let copy_w = (total_w - gap) * 0.46;
            let save_w = (total_w - gap) * 0.54;

            if action_button_with_icon(
                ui,
                "Copy Password",
                MaterialIcon::Copy,
                copy_w,
                46.0,
                OBSIDIAN_SURFACE,
                OBSIDIAN_OUTLINE,
                VAULT_EMERALD,
                true,
            )
            .clicked()
            {
                let pwd = app.generator.current.clone();
                app.copy_to_clipboard(ctx, &pwd, "Generated password copied securely.");
            }

            ui.add_space(gap);

            if action_button_with_icon(
                ui,
                "Save as Account",
                MaterialIcon::Add,
                save_w,
                46.0,
                VAULT_EMERALD,
                Color32::TRANSPARENT,
                ON_PRIMARY,
                true,
            )
            .clicked()
            {
                let pwd = app.generator.current.clone();
                app.current_tab = MainTab::Vault;
                app.open_new_account_modal(Some(pwd));
            }
        });
    });

    ui.add_space(14.0);

    // 3) Exact Android Controls Card (Length slider 8..64 + 5 Material 3 Switch rows)
    obsidian_card_frame().show(ui, |ui| {
        ui.set_min_width(ui.available_width());
        let mut changed = false;

        ui.horizontal(|ui| {
            ui.label(
                egui::RichText::new("Password Length")
                    .size(15.0)
                    .strong()
                    .color(TEXT_CHALK),
            );
            ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                ui.label(
                    egui::RichText::new(format!("{} chars", app.generator.length))
                        .monospace()
                        .size(15.0)
                        .strong()
                        .color(VAULT_EMERALD),
                );
            });
        });

        ui.add_space(6.0);
        ui.spacing_mut().slider_width = ui.available_width();
        if ui
            .add(egui::Slider::new(&mut app.generator.length, 8..=64).show_value(false))
            .changed()
        {
            changed = true;
        }

        ui.add_space(10.0);
        changed |= rule_switch_row(ui, "Uppercase Letters (A–Z)", &mut app.generator.uppercase);
        changed |= rule_switch_row(ui, "Lowercase Letters (a–z)", &mut app.generator.lowercase);
        changed |= rule_switch_row(ui, "Digits (0–9)", &mut app.generator.digits);
        changed |= rule_switch_row(ui, "Special Symbols (!@#$%…)", &mut app.generator.symbols);
        changed |= rule_switch_row(
            ui,
            "Exclude Ambiguous (0, O, l, 1, I)",
            &mut app.generator.exclude_ambiguous,
        );

        if changed {
            app.generator.regenerate();
        }
    });

    // 4) Exact Android Session History (Cleared on Lock)
    if !app.generator.recent_history.is_empty() {
        ui.add_space(16.0);
        ui.label(
            egui::RichText::new("Session History (Cleared on Lock)")
                .size(13.0)
                .strong()
                .color(TEXT_MUTED),
        );
        ui.add_space(8.0);

        let mut copy_past: Option<String> = None;
        for past in &app.generator.recent_history {
            egui::Frame::none()
                .fill(OBSIDIAN_SURFACE)
                .stroke(Stroke::new(1.0_f32, OBSIDIAN_OUTLINE))
                .rounding(Rounding::same(14.0))
                .inner_margin(egui::Margin::symmetric(14.0, 8.0))
                .show(ui, |ui| {
                    ui.set_min_width(ui.available_width());
                    ui.horizontal(|ui| {
                        let text_w = (ui.available_width() - 42.0).max(120.0);
                        ui.allocate_ui_with_layout(
                            Vec2::new(text_w, 24.0),
                            egui::Layout::left_to_right(egui::Align::Center),
                            |ui| {
                                ui.add(
                                    egui::Label::new(
                                        egui::RichText::new(past)
                                            .monospace()
                                            .size(13.0)
                                            .color(TEXT_CHALK),
                                    )
                                    .truncate(),
                                );
                            },
                        );
                        ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                            if ghost_icon_button(
                                ui,
                                MaterialIcon::Copy,
                                TEXT_MUTED,
                                "Copy previous password",
                            )
                            .clicked()
                            {
                                copy_past = Some(past.clone());
                            }
                        });
                    });
                });
            ui.add_space(6.0);
        }
        if let Some(pwd) = copy_past {
            app.copy_to_clipboard(ctx, &pwd, "Password copied securely.");
        }
    }

    ui.add_space(24.0);
}

fn rule_switch_row(ui: &mut egui::Ui, label: &str, value: &mut bool) -> bool {
    let mut changed = false;
    ui.horizontal(|ui| {
        ui.label(egui::RichText::new(label).size(13.5).color(TEXT_CHALK));
        ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
            if material_switch(ui, value).changed() {
                changed = true;
            }
        });
    });
    ui.add_space(6.0);
    changed
}
