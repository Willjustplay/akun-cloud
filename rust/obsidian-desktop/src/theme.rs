use crate::ui::icons::{draw_icon, paint_icon_in_rect, MaterialIcon};
use eframe::egui::{
    self, Color32, FontData, FontDefinitions, FontFamily, FontId, Pos2, Rect, Rounding, Sense,
    Stroke, Vec2,
};
use obsidian_core::crypto::{evaluate_password_strength, StrengthLevel};
use obsidian_core::models::SyncStatus;

// Exact Dark Obsidian Vault Palette matching Android Color.kt & Theme.kt
pub const OBSIDIAN_BG: Color32 = Color32::from_rgb(0x0B, 0x0E, 0x14);
pub const OBSIDIAN_SURFACE: Color32 = Color32::from_rgb(0x13, 0x18, 0x22);
pub const OBSIDIAN_SURFACE_ELEVATED: Color32 = Color32::from_rgb(0x1A, 0x21, 0x30);
pub const OBSIDIAN_SURFACE_HIGHEST: Color32 = Color32::from_rgb(0x22, 0x2C, 0x3F);
pub const OBSIDIAN_OUTLINE: Color32 = Color32::from_rgb(0x27, 0x31, 0x45);

pub const VAULT_EMERALD: Color32 = Color32::from_rgb(0x10, 0xB9, 0x81);
pub const VAULT_EMERALD_DARK: Color32 = Color32::from_rgb(0x06, 0x4E, 0x3B);
pub const VAULT_EMERALD_LIGHT: Color32 = Color32::from_rgb(0x6E, 0xE7, 0xB7);
pub const ON_PRIMARY: Color32 = Color32::from_rgb(0x02, 0x2C, 0x22);

pub const SYNC_CYAN: Color32 = Color32::from_rgb(0x38, 0xBD, 0xF8);
pub const WARNING_AMBER: Color32 = Color32::from_rgb(0xF5, 0x9E, 0x0B);
pub const DANGER_CRIMSON: Color32 = Color32::from_rgb(0xEF, 0x44, 0x44);
pub const DANGER_CRIMSON_DARK: Color32 = Color32::from_rgb(0x45, 0x0A, 0x0A);
pub const ON_ERROR_CONTAINER: Color32 = Color32::from_rgb(0xFE, 0xCA, 0xCA);
pub const NOTE_VIOLET: Color32 = Color32::from_rgb(0xA7, 0x8B, 0xFA);
pub const FILE_BLUE: Color32 = Color32::from_rgb(0x60, 0xA5, 0xFA);

pub const TEXT_CHALK: Color32 = Color32::from_rgb(0xF1, 0xF5, 0xF9);
pub const TEXT_MUTED: Color32 = Color32::from_rgb(0x94, 0xA3, 0xB8);
pub const TEXT_SUBTLE: Color32 = Color32::from_rgb(0x64, 0x74, 0x8B);

static SPACE_GROTESK_TTF: &[u8] = include_bytes!("../assets/space_grotesk.ttf");
static INTER_TTF: &[u8] = include_bytes!("../assets/inter.ttf");
static JETBRAINS_MONO_TTF: &[u8] = include_bytes!("../assets/jetbrains_mono.ttf");
static LOGO_PNG: &[u8] = include_bytes!("../assets/obsidian_vault_logo.png");

pub fn display_font(size: f32) -> FontId {
    FontId::new(size, FontFamily::Name("display".into()))
}

pub fn apply_obsidian_theme(ctx: &egui::Context) {
    let mut fonts = FontDefinitions::default();
    fonts
        .font_data
        .insert("space_grotesk".to_owned(), FontData::from_static(SPACE_GROTESK_TTF));
    fonts
        .font_data
        .insert("inter".to_owned(), FontData::from_static(INTER_TTF));
    fonts
        .font_data
        .insert("jetbrains_mono".to_owned(), FontData::from_static(JETBRAINS_MONO_TTF));

    fonts.families.insert(
        FontFamily::Name("display".into()),
        vec!["space_grotesk".to_owned(), "inter".to_owned()],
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
    visuals.window_rounding = Rounding::same(22.0);
    visuals.extreme_bg_color = OBSIDIAN_BG;
    visuals.faint_bg_color = OBSIDIAN_SURFACE_ELEVATED;
    visuals.code_bg_color = OBSIDIAN_BG;
    visuals.selection.bg_fill = VAULT_EMERALD_DARK;
    visuals.selection.stroke = Stroke::new(1.0_f32, VAULT_EMERALD);

    visuals.widgets.noninteractive.bg_fill = OBSIDIAN_SURFACE;
    visuals.widgets.noninteractive.weak_bg_fill = OBSIDIAN_SURFACE;
    visuals.widgets.noninteractive.bg_stroke = Stroke::new(1.0_f32, OBSIDIAN_OUTLINE);
    visuals.widgets.noninteractive.rounding = Rounding::same(14.0);

    visuals.widgets.inactive.bg_fill = OBSIDIAN_SURFACE;
    visuals.widgets.inactive.weak_bg_fill = OBSIDIAN_SURFACE_ELEVATED;
    visuals.widgets.inactive.bg_stroke = Stroke::new(1.0_f32, OBSIDIAN_OUTLINE);
    visuals.widgets.inactive.rounding = Rounding::same(14.0);

    visuals.widgets.hovered.bg_fill = OBSIDIAN_SURFACE_HIGHEST;
    visuals.widgets.hovered.weak_bg_fill = OBSIDIAN_SURFACE_HIGHEST;
    visuals.widgets.hovered.bg_stroke = Stroke::new(1.0_f32, VAULT_EMERALD);
    visuals.widgets.hovered.rounding = Rounding::same(14.0);

    visuals.widgets.active.bg_fill = VAULT_EMERALD_DARK;
    visuals.widgets.active.weak_bg_fill = VAULT_EMERALD_DARK;
    visuals.widgets.active.bg_stroke = Stroke::new(1.5_f32, VAULT_EMERALD);
    visuals.widgets.active.rounding = Rounding::same(14.0);

    ctx.set_visuals(visuals);

    let mut style = (*ctx.style()).clone();
    style.spacing.item_spacing = Vec2::new(8.0, 8.0);
    style.spacing.button_padding = Vec2::new(14.0, 10.0);
    style.spacing.interact_size.y = 36.0;
    style.spacing.slider_width = 240.0;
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

/// Paints a smooth multi-ring radial ambient glow directly onto `painter`, replicating Compose `Brush.radialGradient`.
pub fn paint_radial_glow(painter: &egui::Painter, center: Pos2, max_radius: f32, color: Color32, peak_alpha: f32) {
    let rings = 10;
    for i in (1..=rings).rev() {
        let t = i as f32 / rings as f32;
        let falloff = (1.0 - t).powi(2);
        let alpha = ((peak_alpha * falloff * 255.0) / 2.2).clamp(0.0, 255.0) as u8;
        if alpha > 0 {
            painter.circle_filled(
                center,
                max_radius * t,
                Color32::from_rgba_unmultiplied(color.r(), color.g(), color.b(), alpha),
            );
        }
    }
}

/// Replicates Android `ObsidianShieldEmblem`: Obsidian crystal logo with soft violet-cyan ambient glow.
pub fn obsidian_emblem(
    ui: &mut egui::Ui,
    logo: Option<&egui::TextureHandle>,
    size: f32,
    show_glow: bool,
) {
    let (rect, _) = ui.allocate_exact_size(Vec2::splat(size), Sense::hover());
    if show_glow {
        paint_radial_glow(ui.painter(), rect.center(), size * 0.66, NOTE_VIOLET, 0.34);
        paint_radial_glow(ui.painter(), rect.center(), size * 0.50, SYNC_CYAN, 0.14);
    }
    if let Some(tex) = logo {
        ui.painter().image(
            tex.id(),
            rect,
            Rect::from_min_max(Pos2::ZERO, Pos2::new(1.0, 1.0)),
            Color32::WHITE,
        );
    }
}

/// Exact Android `ObsidianCard` (RoundedCornerShape(18.dp), 1dp border, 16dp inner padding).
pub fn obsidian_card_frame() -> egui::Frame {
    obsidian_card_frame_tinted(OBSIDIAN_SURFACE, OBSIDIAN_OUTLINE)
}

pub fn obsidian_card_frame_tinted(fill: Color32, border: Color32) -> egui::Frame {
    egui::Frame::none()
        .fill(fill)
        .stroke(Stroke::new(1.0_f32, border))
        .rounding(Rounding::same(18.0))
        .inner_margin(egui::Margin::same(16.0))
}

pub fn elevated_card_frame(accent: Color32) -> egui::Frame {
    egui::Frame::none()
        .fill(OBSIDIAN_SURFACE_ELEVATED)
        .stroke(Stroke::new(1.0_f32, with_alpha(accent, 115)))
        .rounding(Rounding::same(14.0))
        .inner_margin(egui::Margin::same(14.0))
}

pub fn with_alpha(c: Color32, alpha: u8) -> Color32 {
    Color32::from_rgba_unmultiplied(c.r(), c.g(), c.b(), alpha)
}

/// Exact Android `CryptoStatusPill`: rounded-full 14% alpha fill, 7px glowing dot, uppercase JetBrains Mono label.
pub fn status_pill(ui: &mut egui::Ui, label: &str, accent: Color32) {
    egui::Frame::none()
        .fill(with_alpha(accent, 36))
        .rounding(Rounding::same(999.0))
        .inner_margin(egui::Margin::symmetric(10.0, 5.0))
        .show(ui, |ui| {
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = 6.0;
                let (dot_rect, _) = ui.allocate_exact_size(Vec2::splat(7.0), Sense::hover());
                ui.painter().circle_filled(dot_rect.center(), 3.5, accent);
                ui.label(
                    egui::RichText::new(label)
                        .monospace()
                        .size(10.5)
                        .strong()
                        .color(accent),
                );
            });
        });
}

/// Exact Android `SyncStatusBadge` with vector status icon + tinted pill.
pub fn sync_status_badge(ui: &mut egui::Ui, status: SyncStatus) {
    let (bg_alpha, fg, icon) = match status {
        SyncStatus::Synced => (36, VAULT_EMERALD, MaterialIcon::CloudDone),
        SyncStatus::PendingPush => (40, WARNING_AMBER, MaterialIcon::CloudUpload),
        SyncStatus::PendingDelete => (40, DANGER_CRIMSON, MaterialIcon::Warning),
        SyncStatus::Conflict => (52, DANGER_CRIMSON, MaterialIcon::Warning),
    };
    egui::Frame::none()
        .fill(with_alpha(fg, bg_alpha))
        .rounding(Rounding::same(999.0))
        .inner_margin(egui::Margin::symmetric(8.0, 4.0))
        .show(ui, |ui| {
            ui.horizontal(|ui| {
                ui.spacing_mut().item_spacing.x = 5.0;
                draw_icon(ui, icon, 12.5, fg);
                ui.label(
                    egui::RichText::new(status.label())
                        .monospace()
                        .size(10.5)
                        .color(fg),
                );
            });
        });
}

/// Exact Android `PasswordStrengthMeter` (left Strength label, right entropy bits mono, 6px rounded bar).
pub fn password_strength_meter(ui: &mut egui::Ui, password: &str) {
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
            egui::RichText::new(format!("Strength: {}", strength.level.label()))
                .size(11.5)
                .strong()
                .color(color),
        );
        ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
            ui.label(
                egui::RichText::new(format!("{:.0} bits entropy", strength.entropy_bits))
                    .monospace()
                    .size(10.5)
                    .color(TEXT_MUTED),
            );
        });
    });
    ui.add_space(4.0);
    let (rect, _) = ui.allocate_exact_size(Vec2::new(ui.available_width(), 6.0), Sense::hover());
    ui.painter()
        .rect_filled(rect, Rounding::same(999.0), OBSIDIAN_SURFACE_HIGHEST);
    let fill_w = (rect.width() * strength.score.clamp(0.05, 1.0)).max(8.0);
    let fill_rect = Rect::from_min_size(rect.min, Vec2::new(fill_w, rect.height()));
    ui.painter().rect_filled(fill_rect, Rounding::same(999.0), color);
}

/// Material 3 Switch toggle matching Android Compose `Switch`.
pub fn material_switch(ui: &mut egui::Ui, on: &mut bool) -> egui::Response {
    let desired_size = Vec2::new(46.0, 26.0);
    let (rect, mut response) = ui.allocate_exact_size(desired_size, Sense::click());
    if response.clicked() {
        *on = !*on;
        response.mark_changed();
    }
    let anim = ui.ctx().animate_bool(response.id, *on);
    let track_bg = if *on { VAULT_EMERALD } else { OBSIDIAN_SURFACE_HIGHEST };
    let track_stroke = if *on {
        Stroke::NONE
    } else {
        Stroke::new(1.5_f32, TEXT_SUBTLE)
    };
    ui.painter()
        .rect(rect, Rounding::same(999.0), track_bg, track_stroke);
    let thumb_radius = egui::lerp(7.0..=9.5, anim);
    let thumb_x = egui::lerp((rect.left() + 13.0)..=(rect.right() - 13.0), anim);
    let thumb_color = if *on { ON_PRIMARY } else { TEXT_MUTED };
    ui.painter()
        .circle_filled(Pos2::new(thumb_x, rect.center().y), thumb_radius, thumb_color);
    response
}

/// Material 3 FilterChip matching Android `FilterChip` (primaryContainer `#064E3B` + `#6EE7B7` when selected).
pub fn filter_chip(ui: &mut egui::Ui, label: &str, selected: bool) -> egui::Response {
    let fill = if selected {
        VAULT_EMERALD_DARK
    } else {
        OBSIDIAN_SURFACE
    };
    let fg = if selected {
        VAULT_EMERALD_LIGHT
    } else {
        TEXT_MUTED
    };
    let stroke = if selected {
        Stroke::new(1.0_f32, with_alpha(VAULT_EMERALD, 140))
    } else {
        Stroke::new(1.0_f32, OBSIDIAN_OUTLINE)
    };
    ui.add(
        egui::Button::new(egui::RichText::new(label).size(12.5).strong().color(fg))
            .fill(fill)
            .stroke(stroke)
            .rounding(Rounding::same(10.0))
            .min_size(Vec2::new(0.0, 32.0)),
    )
}

/// Primary Material 3 filled emerald button (14dp rounding, crisp dark emerald label, optional leading icon).
pub fn primary_button(label: &str) -> egui::Button<'_> {
    egui::Button::new(egui::RichText::new(label).size(13.5).strong().color(ON_PRIMARY))
        .fill(VAULT_EMERALD)
        .stroke(Stroke::NONE)
        .rounding(Rounding::same(14.0))
        .min_size(Vec2::new(0.0, 44.0))
}

pub fn secondary_button(label: &str) -> egui::Button<'_> {
    egui::Button::new(egui::RichText::new(label).size(13.0).strong().color(TEXT_CHALK))
        .fill(OBSIDIAN_SURFACE_ELEVATED)
        .stroke(Stroke::new(1.0_f32, OBSIDIAN_OUTLINE))
        .rounding(Rounding::same(14.0))
        .min_size(Vec2::new(0.0, 40.0))
}

pub fn danger_button(label: &str) -> egui::Button<'_> {
    egui::Button::new(egui::RichText::new(label).size(13.0).strong().color(DANGER_CRIMSON))
        .fill(with_alpha(DANGER_CRIMSON_DARK, 160))
        .stroke(Stroke::new(1.0_f32, with_alpha(DANGER_CRIMSON, 175)))
        .rounding(Rounding::same(14.0))
        .min_size(Vec2::new(0.0, 44.0))
}

/// Full-width or inline Material 3 icon + label button matching Android `Button` / `OutlinedButton`.
pub fn action_button_with_icon(
    ui: &mut egui::Ui,
    label: &str,
    icon: MaterialIcon,
    width: f32,
    height: f32,
    fill: Color32,
    border: Color32,
    fg: Color32,
    enabled: bool,
) -> egui::Response {
    let effective_fill = if enabled { fill } else { OBSIDIAN_SURFACE_ELEVATED };
    let effective_fg = if enabled { fg } else { TEXT_SUBTLE };
    let effective_border = if enabled { border } else { OBSIDIAN_OUTLINE };

    let sense = if enabled { Sense::click() } else { Sense::hover() };
    let (rect, response) = ui.allocate_exact_size(Vec2::new(width, height), sense);
    let hovered = enabled && response.hovered();
    let bg = if hovered {
        if fill == VAULT_EMERALD {
            Color32::from_rgb(0x16, 0xCC, 0x90)
        } else {
            OBSIDIAN_SURFACE_HIGHEST
        }
    } else {
        effective_fill
    };
    let stroke = if effective_border == Color32::TRANSPARENT {
        Stroke::NONE
    } else {
        Stroke::new(1.0_f32, effective_border)
    };
    ui.painter().rect(rect, Rounding::same(14.0), bg, stroke);

    // Measure text to center icon + label together
    let font_id = FontId::proportional(13.5);
    let galley = ui.painter().layout_no_wrap(label.to_string(), font_id, effective_fg);
    let icon_size = 18.0;
    let gap = 8.0;
    let total_w = icon_size + gap + galley.size().x;
    let start_x = rect.center().x - total_w * 0.5;
    let icon_rect = Rect::from_center_size(
        Pos2::new(start_x + icon_size * 0.5, rect.center().y),
        Vec2::splat(icon_size),
    );
    paint_icon_in_rect(ui.painter(), icon, icon_rect, effective_fg);
    let text_pos = Pos2::new(
        start_x + icon_size + gap,
        rect.center().y - galley.size().y * 0.5,
    );
    ui.painter().galley(text_pos, galley, effective_fg);
    response
}

/// Square rounded-14px surface icon button matching Android dashboard header CloudSync / Lock buttons.
pub fn surface_icon_button(
    ui: &mut egui::Ui,
    icon: MaterialIcon,
    tint: Color32,
    badge_text: Option<&str>,
    fill: Color32,
    border: Color32,
    tooltip: &str,
) -> egui::Response {
    let w = if badge_text.is_some() { 58.0 } else { 42.0 };
    let (rect, response) = ui.allocate_exact_size(Vec2::new(w, 40.0), Sense::click());
    let bg = if response.hovered() {
        OBSIDIAN_SURFACE_HIGHEST
    } else {
        fill
    };
    ui.painter()
        .rect(rect, Rounding::same(14.0), bg, Stroke::new(1.0_f32, border));

    if let Some(badge) = badge_text {
        let icon_rect = Rect::from_center_size(
            Pos2::new(rect.left() + 18.0, rect.center().y),
            Vec2::splat(18.0),
        );
        paint_icon_in_rect(ui.painter(), icon, icon_rect, tint);
        let galley = ui.painter().layout_no_wrap(
            badge.to_string(),
            FontId::monospace(12.0),
            tint,
        );
        ui.painter().galley(
            Pos2::new(rect.left() + 33.0, rect.center().y - galley.size().y * 0.5),
            galley,
            tint,
        );
    } else {
        let icon_rect = Rect::from_center_size(rect.center(), Vec2::splat(18.0));
        paint_icon_in_rect(ui.painter(), icon, icon_rect, tint);
    }
    response.on_hover_text(tooltip)
}

/// Compact 34×34 icon-only ghost button (Copy, Star, Refresh, Close) matching Android `IconButton`.
pub fn ghost_icon_button(
    ui: &mut egui::Ui,
    icon: MaterialIcon,
    tint: Color32,
    tooltip: &str,
) -> egui::Response {
    let (rect, response) = ui.allocate_exact_size(Vec2::splat(34.0), Sense::click());
    if response.hovered() {
        ui.painter()
            .rect_filled(rect, Rounding::same(10.0), OBSIDIAN_SURFACE_ELEVATED);
    }
    let icon_rect = Rect::from_center_size(rect.center(), Vec2::splat(18.5));
    paint_icon_in_rect(ui.painter(), icon, icon_rect, tint);
    response.on_hover_text(tooltip)
}

/// Exact Android `SingleChoiceSegmentedButtonRow` with 2 joined pill segments.
pub fn segmented_two_choice(
    ui: &mut egui::Ui,
    left_label: &str,
    right_label: &str,
    left_selected: bool,
) -> Option<bool> {
    let total_w = ui.available_width();
    let half = total_w * 0.5;
    let h = 40.0;
    let (rect, _) = ui.allocate_exact_size(Vec2::new(total_w, h), Sense::hover());
    let left_rect = Rect::from_min_size(rect.min, Vec2::new(half, h));
    let right_rect = Rect::from_min_size(Pos2::new(rect.min.x + half, rect.min.y), Vec2::new(half, h));

    let left_resp = ui.interact(left_rect, ui.id().with("seg_l"), Sense::click());
    let right_resp = ui.interact(right_rect, ui.id().with("seg_r"), Sense::click());

    let paint_seg = |r: Rect, label: &str, sel: bool, hovered: bool, rounding: Rounding| {
        let fill = if sel {
            VAULT_EMERALD_DARK
        } else if hovered {
            OBSIDIAN_SURFACE_HIGHEST
        } else {
            OBSIDIAN_SURFACE_ELEVATED
        };
        let fg = if sel { VAULT_EMERALD_LIGHT } else { TEXT_MUTED };
        let stroke = Stroke::new(
            1.0_f32,
            if sel { with_alpha(VAULT_EMERALD, 150) } else { OBSIDIAN_OUTLINE },
        );
        ui.painter().rect(r, rounding, fill, stroke);
        let galley = ui
            .painter()
            .layout_no_wrap(label.to_string(), FontId::proportional(13.0), fg);
        ui.painter().galley(
            Pos2::new(
                r.center().x - galley.size().x * 0.5,
                r.center().y - galley.size().y * 0.5,
            ),
            galley,
            fg,
        );
    };

    paint_seg(
        left_rect,
        left_label,
        left_selected,
        left_resp.hovered(),
        Rounding { nw: 999.0, sw: 999.0, ne: 0.0, se: 0.0 },
    );
    paint_seg(
        right_rect,
        right_label,
        !left_selected,
        right_resp.hovered(),
        Rounding { nw: 0.0, sw: 0.0, ne: 999.0, se: 999.0 },
    );

    if left_resp.clicked() {
        Some(true)
    } else if right_resp.clicked() {
        Some(false)
    } else {
        None
    }
}
