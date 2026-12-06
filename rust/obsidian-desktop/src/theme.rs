use eframe::egui::{self, Color32, FontData, FontDefinitions, FontFamily, Rounding, Stroke, Vec2};

// Exact Dark Obsidian Vault Palette matching Android Color.kt
pub const OBSIDIAN_BG: Color32 = Color32::from_rgb(0x0B, 0x0E, 0x14);
pub const OBSIDIAN_SURFACE: Color32 = Color32::from_rgb(0x13, 0x18, 0x22);
pub const OBSIDIAN_SURFACE_ELEVATED: Color32 = Color32::from_rgb(0x1A, 0x21, 0x30);
pub const OBSIDIAN_SURFACE_HIGHEST: Color32 = Color32::from_rgb(0x22, 0x2C, 0x3F);
pub const OBSIDIAN_OUTLINE: Color32 = Color32::from_rgb(0x27, 0x31, 0x45);

pub const VAULT_EMERALD: Color32 = Color32::from_rgb(0x10, 0xB9, 0x81);
pub const VAULT_EMERALD_DARK: Color32 = Color32::from_rgb(0x06, 0x4E, 0x3B);
pub const SYNC_CYAN: Color32 = Color32::from_rgb(0x38, 0xBD, 0xF8);
pub const WARNING_AMBER: Color32 = Color32::from_rgb(0xF5, 0x9E, 0x0B);
pub const DANGER_CRIMSON: Color32 = Color32::from_rgb(0xEF, 0x44, 0x44);
pub const NOTE_VIOLET: Color32 = Color32::from_rgb(0xA7, 0x8B, 0xFA);
pub const FILE_BLUE: Color32 = Color32::from_rgb(0x60, 0xA5, 0xFA);

pub const TEXT_CHALK: Color32 = Color32::from_rgb(0xF1, 0xF5, 0xF9);
pub const TEXT_MUTED: Color32 = Color32::from_rgb(0x94, 0xA3, 0xB8);
pub const TEXT_SUBTLE: Color32 = Color32::from_rgb(0x64, 0x74, 0x8B);

static INTER_TTF: &[u8] = include_bytes!("../assets/inter.ttf");
static JETBRAINS_MONO_TTF: &[u8] = include_bytes!("../assets/jetbrains_mono.ttf");
static LOGO_PNG: &[u8] = include_bytes!("../assets/obsidian_vault_logo.png");

pub fn apply_obsidian_theme(ctx: &egui::Context) {
    // Load bundled Inter + JetBrains Mono fonts
    let mut fonts = FontDefinitions::default();
    fonts.font_data.insert(
        "inter".to_owned(),
        FontData::from_static(INTER_TTF),
    );
    fonts.font_data.insert(
        "jetbrains_mono".to_owned(),
        FontData::from_static(JETBRAINS_MONO_TTF),
    );
    fonts
        .families
        .entry(FontFamily::Proportional)
        .or_default()
        .insert(0, "inter".to_owned());
    fonts
        .families
        .entry(FontFamily::Monospace)
        .or_default()
        .insert(0, "jetbrains_mono".to_owned());
    ctx.set_fonts(fonts);

    let mut visuals = egui::Visuals::dark();
    visuals.dark_mode = true;
    visuals.override_text_color = Some(TEXT_CHALK);
    visuals.panel_fill = OBSIDIAN_BG;
    visuals.window_fill = OBSIDIAN_SURFACE;
    visuals.window_stroke = Stroke::new(1.0_f32, OBSIDIAN_OUTLINE);
    visuals.window_rounding = Rounding::same(16.0);
    visuals.extreme_bg_color = OBSIDIAN_BG;
    visuals.faint_bg_color = OBSIDIAN_SURFACE_ELEVATED;
    visuals.code_bg_color = OBSIDIAN_SURFACE_ELEVATED;
    visuals.selection.bg_fill = VAULT_EMERALD_DARK;
    visuals.selection.stroke = Stroke::new(1.0_f32, VAULT_EMERALD);

    visuals.widgets.noninteractive.bg_fill = OBSIDIAN_SURFACE;
    visuals.widgets.noninteractive.weak_bg_fill = OBSIDIAN_SURFACE;
    visuals.widgets.noninteractive.bg_stroke = Stroke::new(1.0_f32, OBSIDIAN_OUTLINE);
    visuals.widgets.noninteractive.rounding = Rounding::same(10.0);

    visuals.widgets.inactive.bg_fill = OBSIDIAN_SURFACE_ELEVATED;
    visuals.widgets.inactive.weak_bg_fill = OBSIDIAN_SURFACE_ELEVATED;
    visuals.widgets.inactive.bg_stroke = Stroke::new(1.0_f32, OBSIDIAN_OUTLINE);
    visuals.widgets.inactive.rounding = Rounding::same(10.0);

    visuals.widgets.hovered.bg_fill = OBSIDIAN_SURFACE_HIGHEST;
    visuals.widgets.hovered.weak_bg_fill = OBSIDIAN_SURFACE_HIGHEST;
    visuals.widgets.hovered.bg_stroke = Stroke::new(1.0_f32, VAULT_EMERALD);
    visuals.widgets.hovered.rounding = Rounding::same(10.0);

    visuals.widgets.active.bg_fill = VAULT_EMERALD_DARK;
    visuals.widgets.active.weak_bg_fill = VAULT_EMERALD_DARK;
    visuals.widgets.active.bg_stroke = Stroke::new(1.5_f32, VAULT_EMERALD);
    visuals.widgets.active.rounding = Rounding::same(10.0);

    ctx.set_visuals(visuals);

    let mut style = (*ctx.style()).clone();
    style.spacing.item_spacing = Vec2::new(8.0, 8.0);
    style.spacing.button_padding = Vec2::new(14.0, 8.0);
    style.spacing.interact_size.y = 32.0;
    ctx.set_style(style);
}

pub fn load_brand_logo_texture(ctx: &egui::Context) -> Option<egui::TextureHandle> {
    let img = image::load_from_memory(LOGO_PNG).ok()?.to_rgba8();
    let size = [img.width() as usize, img.height() as usize];
    let color_img = egui::ColorImage::from_rgba_unmultiplied(size, img.as_raw());
    Some(ctx.load_texture(
        "obsidian_brand_logo",
        color_img,
        egui::TextureOptions::LINEAR,
    ))
}

pub fn card_frame() -> egui::Frame {
    egui::Frame::none()
        .fill(OBSIDIAN_SURFACE)
        .stroke(Stroke::new(1.0_f32, OBSIDIAN_OUTLINE))
        .rounding(Rounding::same(16.0))
        .inner_margin(egui::Margin::same(16.0))
}

pub fn elevated_card_frame(accent: Color32) -> egui::Frame {
    egui::Frame::none()
        .fill(OBSIDIAN_SURFACE_ELEVATED)
        .stroke(Stroke::new(1.0_f32, accent.linear_multiply(0.5)))
        .rounding(Rounding::same(14.0))
        .inner_margin(egui::Margin::same(14.0))
}

pub fn primary_button(label: &str) -> egui::Button<'_> {
    egui::Button::new(
        egui::RichText::new(label)
            .strong()
            .color(Color32::from_rgb(0x04, 0x20, 0x16)),
    )
    .fill(VAULT_EMERALD)
    .stroke(Stroke::NONE)
    .rounding(Rounding::same(10.0))
    .min_size(Vec2::new(0.0, 36.0))
}

pub fn danger_button(label: &str) -> egui::Button<'_> {
    egui::Button::new(egui::RichText::new(label).strong().color(TEXT_CHALK))
        .fill(Color32::from_rgb(0x7F, 0x1D, 0x1D))
        .stroke(Stroke::new(1.0_f32, DANGER_CRIMSON))
        .rounding(Rounding::same(10.0))
        .min_size(Vec2::new(0.0, 36.0))
}

pub fn secondary_button(label: &str) -> egui::Button<'_> {
    egui::Button::new(egui::RichText::new(label).color(TEXT_CHALK))
        .fill(OBSIDIAN_SURFACE_ELEVATED)
        .stroke(Stroke::new(1.0_f32, OBSIDIAN_OUTLINE))
        .rounding(Rounding::same(10.0))
        .min_size(Vec2::new(0.0, 34.0))
}

pub fn status_pill(ui: &mut egui::Ui, label: &str, accent: Color32) {
    let fill = Color32::from_rgba_unmultiplied(accent.r(), accent.g(), accent.b(), 34);
    egui::Frame::none()
        .fill(fill)
        .stroke(Stroke::new(1.0_f32, accent.linear_multiply(0.55)))
        .rounding(Rounding::same(99.0))
        .inner_margin(egui::Margin::symmetric(10.0, 4.0))
        .show(ui, |ui| {
            ui.label(
                egui::RichText::new(label)
                    .monospace()
                    .size(11.0)
                    .strong()
                    .color(accent),
            );
        });
}
