use crate::app::{MainTab, ObsidianDesktopApp};
use crate::theme::{
    card_frame, elevated_card_frame, primary_button, secondary_button, TEXT_CHALK, TEXT_MUTED,
    VAULT_EMERALD,
};
use crate::ui::auth::render_strength_meter;
use eframe::egui::{self, Vec2};

pub fn render_generator(app: &mut ObsidianDesktopApp, ctx: &egui::Context, ui: &mut egui::Ui) {
    ui.label(
        egui::RichText::new("Password Generator")
            .size(24.0)
            .strong()
            .color(TEXT_CHALK),
    );
    ui.label(
        egui::RichText::new("Cryptographically secure random passwords generated via OS CSPRNG.")
            .size(12.5)
            .color(TEXT_MUTED),
    );
    ui.add_space(16.0);

    let max_w = ui.available_width().min(680.0);
    ui.allocate_ui_with_layout(
        Vec2::new(max_w, 0.0),
        egui::Layout::top_down(egui::Align::LEFT),
        |ui| {
            card_frame().show(ui, |ui| {
                ui.set_min_width(ui.available_width());

                elevated_card_frame(VAULT_EMERALD).show(ui, |ui| {
                    ui.set_min_width(ui.available_width());
                    ui.label(
                        egui::RichText::new(&app.generator.current)
                            .monospace()
                            .size(21.0)
                            .strong()
                            .color(VAULT_EMERALD),
                    );
                });

                render_strength_meter(ui, &app.generator.current);
                ui.add_space(14.0);

                ui.horizontal(|ui| {
                    if ui.add(primary_button("Copy Password")).clicked() {
                        let pwd = app.generator.current.clone();
                        app.copy_to_clipboard(ctx, &pwd, "Generated password copied to clipboard.");
                    }
                    if ui.add(secondary_button("Regenerate")).clicked() {
                        app.generator.regenerate();
                    }
                    if ui.add(secondary_button("Save as Account")).clicked() {
                        let pwd = app.generator.current.clone();
                        app.current_tab = MainTab::Vault;
                        app.open_new_account_modal(Some(pwd));
                    }
                });

                ui.add_space(18.0);
                ui.separator();
                ui.add_space(12.0);

                let mut changed = false;
                ui.horizontal(|ui| {
                    ui.label(
                        egui::RichText::new(format!("Length: {} characters", app.generator.length))
                            .strong()
                            .color(TEXT_CHALK),
                    );
                    if ui
                        .add(egui::Slider::new(&mut app.generator.length, 6..=64).show_value(false))
                        .changed()
                    {
                        changed = true;
                    }
                });
                ui.add_space(8.0);
                changed |= ui
                    .checkbox(&mut app.generator.uppercase, "Uppercase (A-Z)")
                    .changed();
                changed |= ui
                    .checkbox(&mut app.generator.lowercase, "Lowercase (a-z)")
                    .changed();
                changed |= ui
                    .checkbox(&mut app.generator.digits, "Digits (0-9)")
                    .changed();
                changed |= ui
                    .checkbox(&mut app.generator.symbols, "Symbols (!@#$%^&*…)")
                    .changed();
                changed |= ui
                    .checkbox(
                        &mut app.generator.exclude_ambiguous,
                        "Exclude ambiguous characters (0, O, 1, l, I)",
                    )
                    .changed();

                if changed {
                    app.generator.regenerate();
                }
            });
        },
    );
}
