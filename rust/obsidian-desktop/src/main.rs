#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod app;
mod theme;
mod ui;

use eframe::egui;

static WINDOW_ICON_PNG: &[u8] = include_bytes!("../assets/window_icon.png");

fn load_window_icon() -> Option<egui::IconData> {
    let img = image::load_from_memory(WINDOW_ICON_PNG).ok()?.to_rgba8();
    let (width, height) = img.dimensions();
    Some(egui::IconData {
        rgba: img.into_raw(),
        width,
        height,
    })
}

fn main() -> eframe::Result<()> {
    let mut viewport = egui::ViewportBuilder::default()
        .with_title("ObsidianVault")
        .with_inner_size([1120.0, 760.0])
        .with_min_inner_size([780.0, 560.0])
        .with_drag_and_drop(true);

    if let Some(icon) = load_window_icon() {
        viewport = viewport.with_icon(std::sync::Arc::new(icon));
    }

    let options = eframe::NativeOptions {
        viewport,
        ..Default::default()
    };

    eframe::run_native(
        "ObsidianVault",
        options,
        Box::new(|cc| Ok(Box::new(app::ObsidianDesktopApp::new(cc)))),
    )
}
