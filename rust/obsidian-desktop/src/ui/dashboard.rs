use crate::app::{format_file_size, format_timestamp, ActiveModal, ObsidianDesktopApp, VaultFilter};
use crate::theme::{
    card_frame, primary_button, secondary_button, status_pill, DANGER_CRIMSON, FILE_BLUE,
    NOTE_VIOLET, OBSIDIAN_OUTLINE, OBSIDIAN_SURFACE, OBSIDIAN_SURFACE_ELEVATED, SYNC_CYAN,
    TEXT_CHALK, TEXT_MUTED, TEXT_SUBTLE, VAULT_EMERALD, WARNING_AMBER,
};
use eframe::egui::{self, Color32, Rounding, Stroke, Vec2};
use obsidian_core::models::{DecryptedItemData, DecryptedVaultItem, SyncStatus, VaultCategory};

pub fn render_dashboard(app: &mut ObsidianDesktopApp, ctx: &egui::Context, ui: &mut egui::Ui) {
    // Top Header Row
    ui.horizontal(|ui| {
        ui.vertical(|ui| {
            ui.label(
                egui::RichText::new("Vault Dashboard")
                    .size(24.0)
                    .strong()
                    .color(TEXT_CHALK),
            );
            ui.label(
                egui::RichText::new(format!(
                    "{} encrypted records stored locally · zero-knowledge AES-256-GCM",
                    app.items.len()
                ))
                .size(12.5)
                .color(TEXT_MUTED),
            );
        });

        ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
            if ui.add(secondary_button("+ File")).clicked() {
                app.open_new_file_modal();
            }
            if ui.add(secondary_button("+ Note")).clicked() {
                app.open_new_note_modal();
            }
            if ui.add(primary_button("+ Account")).clicked() {
                app.open_new_account_modal(None);
            }
        });
    });

    ui.add_space(14.0);

    // Quick Stat Tiles
    let accounts = app
        .items
        .iter()
        .filter(|i| i.category == VaultCategory::Account)
        .count();
    let notes = app
        .items
        .iter()
        .filter(|i| i.category == VaultCategory::Note)
        .count();
    let files = app
        .items
        .iter()
        .filter(|i| i.category == VaultCategory::File)
        .count();
    let pending = app.pending_counts.total_pending();

    ui.columns(4, |cols| {
        render_stat_tile(&mut cols[0], "Accounts", &accounts.to_string(), VAULT_EMERALD);
        render_stat_tile(&mut cols[1], "Secure Notes", &notes.to_string(), NOTE_VIOLET);
        render_stat_tile(&mut cols[2], "Encrypted Files", &files.to_string(), FILE_BLUE);
        render_stat_tile(
            &mut cols[3],
            "Pending Sync",
            &pending.to_string(),
            if pending > 0 { WARNING_AMBER } else { SYNC_CYAN },
        );
    });

    ui.add_space(14.0);

    // Search & Filter Bar
    ui.horizontal(|ui| {
        ui.add_sized(
            Vec2::new((ui.available_width() * 0.42).max(200.0), 34.0),
            egui::TextEdit::singleline(&mut app.search_query)
                .hint_text("Search titles, usernames, URLs, tags…"),
        );
        if !app.search_query.is_empty() && ui.add(secondary_button("Clear")).clicked() {
            app.search_query.clear();
        }
        ui.add_space(8.0);
        for filter in [
            VaultFilter::All,
            VaultFilter::Accounts,
            VaultFilter::Notes,
            VaultFilter::Files,
            VaultFilter::Favorites,
        ] {
            let selected = app.selected_filter == filter;
            let btn = if selected {
                primary_button(filter.label())
            } else {
                secondary_button(filter.label())
            };
            if ui.add(btn).clicked() {
                app.selected_filter = filter;
            }
        }
    });

    ui.add_space(12.0);

    let filtered = app.filtered_items();

    // Scrollable Vault Items List
    egui::ScrollArea::vertical()
        .auto_shrink([false, false])
        .show(ui, |ui| {
            if filtered.is_empty() {
                ui.add_space(28.0);
                card_frame().show(ui, |ui| {
                    ui.set_min_width(ui.available_width());
                    ui.vertical_centered(|ui| {
                        ui.add_space(24.0);
                        if let Some(tex) = &app.logo_texture {
                            ui.add(egui::Image::new(tex).fit_to_exact_size(Vec2::splat(74.0)));
                        }
                        ui.add_space(12.0);
                        let title = if app.items.is_empty() {
                            "Your ObsidianVault is Empty"
                        } else {
                            "No Matching Vault Records"
                        };
                        let body = if app.items.is_empty() {
                            "Add an account, secure note, or encrypted file — or Pull your existing vault from GitHub Sync."
                        } else {
                            "Try clearing your search query or switching category filters."
                        };
                        ui.label(egui::RichText::new(title).size(18.0).strong().color(TEXT_CHALK));
                        ui.add_space(4.0);
                        ui.label(egui::RichText::new(body).size(13.0).color(TEXT_MUTED));
                        ui.add_space(24.0);
                    });
                });
                return;
            }

            let mut clicked_open: Option<String> = None;
            let mut clicked_favorite: Option<DecryptedVaultItem> = None;
            let mut quick_copy: Option<(String, String)> = None;

            for item in &filtered {
                let accent = category_color(item.category);
                let border = if item.sync_status == SyncStatus::Conflict {
                    DANGER_CRIMSON
                } else {
                    OBSIDIAN_OUTLINE
                };

                egui::Frame::none()
                    .fill(OBSIDIAN_SURFACE)
                    .stroke(Stroke::new(1.0_f32, border))
                    .rounding(Rounding::same(14.0))
                    .inner_margin(egui::Margin::same(14.0))
                    .show(ui, |ui| {
                        ui.set_min_width(ui.available_width());
                        ui.horizontal(|ui| {
                            // Category badge
                            status_pill(ui, item.category.display_label(), accent);
                            ui.add_space(6.0);

                            // Title & subtitle (clickable to open detail)
                            let title_resp = ui
                                .vertical(|ui| {
                                    ui.label(
                                        egui::RichText::new(item.title())
                                            .size(15.0)
                                            .strong()
                                            .color(TEXT_CHALK),
                                    );
                                    let subtitle = match &item.data {
                                        DecryptedItemData::Account(a) => {
                                            if !a.username.is_empty() {
                                                a.username.clone()
                                            } else if !a.url.is_empty() {
                                                a.url.clone()
                                            } else {
                                                "Encrypted Account".into()
                                            }
                                        }
                                        DecryptedItemData::Note(n) => {
                                            let preview: String = n
                                                .content
                                                .lines()
                                                .next()
                                                .unwrap_or("")
                                                .chars()
                                                .take(72)
                                                .collect();
                                            if preview.is_empty() {
                                                "Encrypted Note".into()
                                            } else {
                                                preview
                                            }
                                        }
                                        DecryptedItemData::File(f) => format!(
                                            "{} · {}",
                                            f.file_name,
                                            format_file_size(f.file_size_bytes)
                                        ),
                                    };
                                    ui.label(
                                        egui::RichText::new(subtitle)
                                            .size(12.5)
                                            .color(TEXT_MUTED),
                                    );
                                })
                                .response
                                .interact(egui::Sense::click());

                            if title_resp.clicked() {
                                clicked_open = Some(item.id.clone());
                            }

                            ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                                if ui.add(secondary_button("Open")).clicked() {
                                    clicked_open = Some(item.id.clone());
                                }
                                let star_label = if item.is_favorite() { "★" } else { "☆" };
                                if ui
                                    .add(
                                        egui::Button::new(
                                            egui::RichText::new(star_label).size(16.0).color(
                                                if item.is_favorite() {
                                                    WARNING_AMBER
                                                } else {
                                                    TEXT_MUTED
                                                },
                                            ),
                                        )
                                        .fill(OBSIDIAN_SURFACE_ELEVATED)
                                        .rounding(Rounding::same(8.0)),
                                    )
                                    .clicked()
                                {
                                    clicked_favorite = Some(item.clone());
                                }

                                match &item.data {
                                    DecryptedItemData::Account(a) => {
                                        if ui.add(secondary_button("Copy Password")).clicked() {
                                            quick_copy = Some((
                                                a.password.clone(),
                                                "Password copied to clipboard.".into(),
                                            ));
                                        }
                                    }
                                    DecryptedItemData::Note(n) => {
                                        if ui.add(secondary_button("Copy Note")).clicked() {
                                            quick_copy = Some((
                                                n.content.clone(),
                                                "Note copied to clipboard.".into(),
                                            ));
                                        }
                                    }
                                    DecryptedItemData::File(_) => {}
                                }
                            });
                        });

                        ui.add_space(8.0);
                        ui.horizontal(|ui| {
                            let (sync_label, sync_color) = sync_status_style(item.sync_status);
                            status_pill(ui, sync_label, sync_color);
                            for tag in item.tags().iter().take(4) {
                                ui.label(
                                    egui::RichText::new(format!("#{tag}"))
                                        .size(11.5)
                                        .color(TEXT_MUTED),
                                );
                            }
                            ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                                ui.label(
                                    egui::RichText::new(format_timestamp(item.updated_at))
                                        .size(11.5)
                                        .color(TEXT_SUBTLE),
                                );
                            });
                        });
                    });
                ui.add_space(8.0);
            }

            if let Some(id) = clicked_open {
                app.active_modal = ActiveModal::ViewDetail {
                    item_id: id,
                    show_secret: false,
                };
            }
            if let Some(item) = clicked_favorite {
                if let Ok(svc) = app.service.lock() {
                    let _ = svc.toggle_favorite(&item);
                }
                app.refresh_snapshot();
            }
            if let Some((secret, notice)) = quick_copy {
                app.copy_to_clipboard(ctx, &secret, &notice);
            }
        });
}

fn render_stat_tile(ui: &mut egui::Ui, label: &str, value: &str, accent: Color32) {
    card_frame().show(ui, |ui| {
        ui.set_min_width(ui.available_width());
        ui.label(egui::RichText::new(label).size(12.0).color(TEXT_MUTED));
        ui.add_space(4.0);
        ui.label(
            egui::RichText::new(value)
                .size(22.0)
                .strong()
                .monospace()
                .color(accent),
        );
    });
}

pub fn category_color(category: VaultCategory) -> Color32 {
    match category {
        VaultCategory::Account => VAULT_EMERALD,
        VaultCategory::Note => NOTE_VIOLET,
        VaultCategory::File => FILE_BLUE,
    }
}

pub fn sync_status_style(status: SyncStatus) -> (&'static str, Color32) {
    match status {
        SyncStatus::Synced => ("Synced", VAULT_EMERALD),
        SyncStatus::PendingPush => ("Pending Push", WARNING_AMBER),
        SyncStatus::PendingDelete => ("Pending Delete", DANGER_CRIMSON),
        SyncStatus::Conflict => ("Conflict", DANGER_CRIMSON),
    }
}
