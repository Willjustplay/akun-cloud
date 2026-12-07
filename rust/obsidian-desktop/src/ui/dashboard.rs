use crate::app::{
    format_file_size, format_timestamp, ActiveModal, MainTab, ObsidianDesktopApp, VaultFilter,
};
use crate::theme::{
    display_font, filter_chip, ghost_icon_button, obsidian_card_frame, obsidian_card_frame_tinted,
    obsidian_emblem, status_pill, surface_icon_button, sync_status_badge, with_alpha,
    DANGER_CRIMSON, DANGER_CRIMSON_DARK, FILE_BLUE, NOTE_VIOLET, OBSIDIAN_OUTLINE,
    OBSIDIAN_SURFACE, OBSIDIAN_SURFACE_ELEVATED, OBSIDIAN_SURFACE_HIGHEST, ON_ERROR_CONTAINER,
    ON_PRIMARY, SYNC_CYAN, TEXT_CHALK, TEXT_MUTED, TEXT_SUBTLE, VAULT_EMERALD, WARNING_AMBER,
};
use crate::ui::icons::{draw_icon, paint_icon_in_rect, MaterialIcon};
use eframe::egui::{self, Color32, Pos2, Rect, Rounding, Sense, Stroke, Vec2};
use obsidian_core::models::{DecryptedItemData, DecryptedVaultItem, SyncStatus, VaultCategory};

pub fn render_dashboard(app: &mut ObsidianDesktopApp, ctx: &egui::Context, ui: &mut egui::Ui) {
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
                        render_dashboard_column(app, ctx, ui);
                    },
                );
            });
        });

    // Exact Android FloatingActionButton + Expandable SpeedDial overlay at bottom-right
    render_floating_add_fab(app, ctx);
}

fn render_dashboard_column(app: &mut ObsidianDesktopApp, ctx: &egui::Context, ui: &mut egui::Ui) {
    // 1) Exact Android Top Header Row: Logo + ObsidianVault + Pill | CloudSync + Lock surface buttons
    ui.horizontal(|ui| {
        obsidian_emblem(ui, app.logo_texture.as_ref(), 44.0, true);
        ui.add_space(4.0);
        ui.vertical(|ui| {
            ui.label(
                egui::RichText::new("ObsidianVault")
                    .font(display_font(25.0))
                    .strong()
                    .color(TEXT_CHALK),
            );
            ui.add_space(2.0);
            status_pill(ui, "AES-256-GCM UNLOCKED", VAULT_EMERALD);
        });

        ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
            if surface_icon_button(
                ui,
                MaterialIcon::Lock,
                TEXT_CHALK,
                None,
                OBSIDIAN_SURFACE_ELEVATED,
                OBSIDIAN_OUTLINE,
                "Lock Vault Now",
            )
            .clicked()
            {
                app.lock_vault_now();
            }

            let pending = app.pending_counts.total_pending();
            let pending_str = pending.to_string();
            if surface_icon_button(
                ui,
                MaterialIcon::CloudSync,
                if pending > 0 { WARNING_AMBER } else { SYNC_CYAN },
                if pending > 0 { Some(pending_str.as_str()) } else { None },
                if pending > 0 {
                    with_alpha(WARNING_AMBER, 42)
                } else {
                    OBSIDIAN_SURFACE_ELEVATED
                },
                if pending > 0 {
                    with_alpha(WARNING_AMBER, 130)
                } else {
                    OBSIDIAN_OUTLINE
                },
                "Open GitHub Cloud Sync",
            )
            .clicked()
            {
                app.current_tab = MainTab::Sync;
                app.fab_expanded = false;
            }
        });
    });

    ui.add_space(12.0);

    // 2) Exact Android Summary Metrics Strip: single ObsidianCard showing accounts/ | notes/ | files/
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

    obsidian_card_frame().show(ui, |ui| {
        ui.set_min_width(ui.available_width());
        // Subtle emerald/cyan corner accents matching Android horizontal gradient strip
        let rect = ui.max_rect();
        ui.painter().rect_filled(
            Rect::from_min_max(rect.min, Pos2::new(rect.left() + rect.width() * 0.35, rect.bottom())),
            Rounding::same(14.0),
            with_alpha(VAULT_EMERALD, 14),
        );
        ui.painter().rect_filled(
            Rect::from_min_max(Pos2::new(rect.left() + rect.width() * 0.65, rect.top()), rect.max),
            Rounding::same(14.0),
            with_alpha(SYNC_CYAN, 14),
        );

        ui.columns(3, |cols| {
            render_android_stat_tile(&mut cols[0], "accounts/", accounts, VAULT_EMERALD);
            render_android_stat_tile(&mut cols[1], "notes/", notes, NOTE_VIOLET);
            render_android_stat_tile(&mut cols[2], "files/", files, FILE_BLUE);
        });
    });

    // 3) Conflict Banner if any
    if app.pending_counts.conflicts > 0 {
        ui.add_space(10.0);
        obsidian_card_frame_tinted(
            with_alpha(DANGER_CRIMSON_DARK, 150),
            with_alpha(DANGER_CRIMSON, 160),
        )
        .show(ui, |ui| {
            ui.set_min_width(ui.available_width());
            ui.horizontal(|ui| {
                draw_icon(ui, MaterialIcon::Warning, 22.0, DANGER_CRIMSON);
                ui.add_space(6.0);
                ui.vertical(|ui| {
                    ui.label(
                        egui::RichText::new(format!(
                            "{} Sync Conflict(s) Detected",
                            app.pending_counts.conflicts
                        ))
                        .size(13.5)
                        .strong()
                        .color(ON_ERROR_CONTAINER),
                    );
                    ui.label(
                        egui::RichText::new(
                            "Click any highlighted item to keep local changes or restore remote GitHub data.",
                        )
                        .size(12.0)
                        .color(with_alpha(ON_ERROR_CONTAINER, 215)),
                    );
                });
            });
        });
    }

    ui.add_space(12.0);

    // 4) Exact Android Full-Width Rounded-16 Search Bar with leading Search icon & trailing Clear button
    egui::Frame::none()
        .fill(OBSIDIAN_SURFACE)
        .stroke(Stroke::new(1.0_f32, OBSIDIAN_OUTLINE))
        .rounding(Rounding::same(16.0))
        .inner_margin(egui::Margin::symmetric(12.0, 6.0))
        .show(ui, |ui| {
            ui.set_min_width(ui.available_width());
            ui.horizontal(|ui| {
                draw_icon(ui, MaterialIcon::Search, 18.0, TEXT_MUTED);
                ui.add_space(4.0);
                let field_w = if app.search_query.is_empty() {
                    ui.available_width()
                } else {
                    (ui.available_width() - 36.0).max(100.0)
                };
                ui.add_sized(
                    Vec2::new(field_w, 30.0),
                    egui::TextEdit::singleline(&mut app.search_query)
                        .frame(false)
                        .hint_text("Search accounts, notes, files, or #tags…"),
                );
                if !app.search_query.is_empty()
                    && ghost_icon_button(ui, MaterialIcon::Close, TEXT_MUTED, "Clear search")
                        .clicked()
                {
                    app.search_query.clear();
                }
            });
        });

    ui.add_space(10.0);

    // 5) Exact Android Category FilterChip Row
    ui.horizontal_wrapped(|ui| {
        ui.spacing_mut().item_spacing = Vec2::new(8.0, 6.0);
        for filter in [
            VaultFilter::All,
            VaultFilter::Accounts,
            VaultFilter::Notes,
            VaultFilter::Files,
            VaultFilter::Favorites,
        ] {
            if filter_chip(ui, filter.label(), app.selected_filter == filter).clicked() {
                app.selected_filter = filter;
            }
        }
    });

    ui.add_space(12.0);

    // 6) Vault Items or Empty State
    let filtered = app.filtered_items();
    if filtered.is_empty() {
        ui.add_space(8.0);
        obsidian_card_frame().show(ui, |ui| {
            ui.set_min_width(ui.available_width());
            ui.vertical_centered(|ui| {
                ui.add_space(24.0);
                obsidian_emblem(ui, app.logo_texture.as_ref(), 76.0, true);
                ui.add_space(14.0);
                let title = if app.items.is_empty() {
                    "Your Vault is Empty"
                } else {
                    "No Matching Vault Records"
                };
                let body = if app.items.is_empty() {
                    "Click the + button to encrypt an account, secure note, or file — or Pull from GitHub Sync."
                } else {
                    "Try clearing your search query or switching category filters."
                };
                ui.label(
                    egui::RichText::new(title)
                        .font(display_font(19.0))
                        .strong()
                        .color(TEXT_CHALK),
                );
                ui.add_space(6.0);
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
            with_alpha(DANGER_CRIMSON, 180)
        } else {
            OBSIDIAN_OUTLINE
        };

        let card_resp = obsidian_card_frame_tinted(OBSIDIAN_SURFACE, border).show(ui, |ui| {
            ui.set_min_width(ui.available_width());

            // Top row: 44×44 colored icon tile + Title/Subtitle + Copy/Star icon buttons
            ui.horizontal(|ui| {
                // Exact Android 44dp rounded-13dp category icon box
                let (tile_rect, tile_resp) =
                    ui.allocate_exact_size(Vec2::splat(44.0), Sense::click());
                ui.painter().rect_filled(
                    tile_rect,
                    Rounding::same(13.0),
                    with_alpha(accent, 36),
                );
                let icon_rect = Rect::from_center_size(tile_rect.center(), Vec2::splat(22.0));
                paint_icon_in_rect(ui.painter(), category_icon(item.category), icon_rect, accent);
                if tile_resp.clicked() {
                    clicked_open = Some(item.id.clone());
                }

                ui.add_space(4.0);

                // Clickable Title + Subtitle column
                let subtitle = match &item.data {
                    DecryptedItemData::Account(a) => {
                        if !a.username.is_empty() {
                            a.username.clone()
                        } else if !a.url.is_empty() {
                            a.url.clone()
                        } else {
                            "Account credential".into()
                        }
                    }
                    DecryptedItemData::Note(n) => {
                        let preview: String = n
                            .content
                            .lines()
                            .find(|l| !l.trim().is_empty())
                            .unwrap_or("")
                            .chars()
                            .take(64)
                            .collect();
                        if preview.is_empty() {
                            "Empty encrypted note".into()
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

                let text_col_w = (ui.available_width() - 86.0).max(120.0);
                let title_resp = ui
                    .allocate_ui_with_layout(
                        Vec2::new(text_col_w, 44.0),
                        egui::Layout::top_down(egui::Align::LEFT),
                        |ui| {
                            ui.add_space(2.0);
                            ui.add(
                                egui::Label::new(
                                    egui::RichText::new(item.title())
                                        .size(15.0)
                                        .strong()
                                        .color(TEXT_CHALK),
                                )
                                .truncate(),
                            );
                            let sub_rt = egui::RichText::new(subtitle).size(12.0).color(TEXT_MUTED);
                            ui.add(
                                egui::Label::new(if item.category == VaultCategory::File {
                                    sub_rt.monospace()
                                } else {
                                    sub_rt
                                })
                                .truncate(),
                            );
                        },
                    )
                    .response
                    .interact(Sense::click());
                if title_resp.clicked() {
                    clicked_open = Some(item.id.clone());
                }

                ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                    // Favorite Star IconButton
                    let star_icon = if item.is_favorite() {
                        MaterialIcon::StarFilled
                    } else {
                        MaterialIcon::StarOutline
                    };
                    if ghost_icon_button(
                        ui,
                        star_icon,
                        if item.is_favorite() {
                            WARNING_AMBER
                        } else {
                            TEXT_MUTED
                        },
                        if item.is_favorite() {
                            "Remove favorite"
                        } else {
                            "Mark favorite"
                        },
                    )
                    .clicked()
                    {
                        clicked_favorite = Some(item.clone());
                    }

                    // Quick Copy IconButton (Accounts & Notes)
                    match &item.data {
                        DecryptedItemData::Account(a) => {
                            if ghost_icon_button(
                                ui,
                                MaterialIcon::Copy,
                                TEXT_MUTED,
                                "Quick copy password",
                            )
                            .clicked()
                            {
                                quick_copy = Some((
                                    a.password.clone(),
                                    "Password copied securely.".into(),
                                ));
                            }
                        }
                        DecryptedItemData::Note(n) => {
                            if ghost_icon_button(
                                ui,
                                MaterialIcon::Copy,
                                TEXT_MUTED,
                                "Quick copy note",
                            )
                            .clicked()
                            {
                                quick_copy =
                                    Some((n.content.clone(), "Note copied securely.".into()));
                            }
                        }
                        DecryptedItemData::File(_) => {}
                    }
                });
            });

            ui.add_space(10.0);

            // Bottom row: SyncStatusBadge + #tag rounded pills | Timestamp
            ui.horizontal(|ui| {
                sync_status_badge(ui, item.sync_status);
                for tag in item.tags().iter().take(3) {
                    egui::Frame::none()
                        .fill(OBSIDIAN_SURFACE_HIGHEST)
                        .rounding(Rounding::same(999.0))
                        .inner_margin(egui::Margin::symmetric(8.0, 3.0))
                        .show(ui, |ui| {
                            ui.label(
                                egui::RichText::new(format!("#{tag}"))
                                    .monospace()
                                    .size(10.5)
                                    .color(TEXT_MUTED),
                            );
                        });
                }

                ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                    ui.label(
                        egui::RichText::new(format_timestamp(item.updated_at))
                            .monospace()
                            .size(10.5)
                            .color(TEXT_SUBTLE),
                    );
                });
            });
        });

        if card_resp.response.interact(Sense::click()).clicked() && clicked_open.is_none() {
            clicked_open = Some(item.id.clone());
        }

        ui.add_space(10.0);
    }

    // Reserve bottom space so floating FAB never covers the last card
    ui.add_space(88.0);

    if let Some(id) = clicked_open {
        app.fab_expanded = false;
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
}

fn render_android_stat_tile(ui: &mut egui::Ui, folder_label: &str, count: usize, accent: Color32) {
    ui.vertical_centered(|ui| {
        ui.label(
            egui::RichText::new(count.to_string())
                .monospace()
                .size(20.0)
                .strong()
                .color(accent),
        );
        ui.label(
            egui::RichText::new(folder_label)
                .monospace()
                .size(10.5)
                .color(TEXT_MUTED),
        );
    });
}

fn render_floating_add_fab(app: &mut ObsidianDesktopApp, ctx: &egui::Context) {
    // Raise slightly higher on narrow screens where bottom NavigationBar is active
    let bottom_offset = if ctx.screen_rect().width() < 680.0 {
        -84.0
    } else {
        -24.0
    };

    egui::Area::new(egui::Id::new("obsidian_vault_fab"))
        .anchor(egui::Align2::RIGHT_BOTTOM, Vec2::new(-24.0, bottom_offset))
        .order(egui::Order::Foreground)
        .show(ctx, |ui| {
            ui.with_layout(egui::Layout::top_down(egui::Align::RIGHT), |ui| {
                if app.fab_expanded {
                    if render_speed_dial_row(ui, "Add File", MaterialIcon::FolderZip, FILE_BLUE) {
                        app.fab_expanded = false;
                        app.open_new_file_modal();
                    }
                    ui.add_space(8.0);
                    if render_speed_dial_row(ui, "Add Note", MaterialIcon::Note, NOTE_VIOLET) {
                        app.fab_expanded = false;
                        app.open_new_note_modal();
                    }
                    ui.add_space(8.0);
                    if render_speed_dial_row(ui, "Add Account", MaterialIcon::Key, VAULT_EMERALD) {
                        app.fab_expanded = false;
                        app.open_new_account_modal(None);
                    }
                    ui.add_space(12.0);
                }

                // Exact Android 56×56 rounded-18dp Emerald FloatingActionButton
                let (fab_rect, fab_resp) = ui.allocate_exact_size(Vec2::splat(56.0), Sense::click());
                let fill = if fab_resp.hovered() {
                    Color32::from_rgb(0x16, 0xCC, 0x90)
                } else {
                    VAULT_EMERALD
                };
                ui.painter()
                    .rect_filled(fab_rect, Rounding::same(18.0), fill);
                let icon_rect = Rect::from_center_size(fab_rect.center(), Vec2::splat(24.0));
                paint_icon_in_rect(
                    ui.painter(),
                    if app.fab_expanded {
                        MaterialIcon::Close
                    } else {
                        MaterialIcon::Add
                    },
                    icon_rect,
                    ON_PRIMARY,
                );
                if fab_resp.on_hover_text("Add encrypted record").clicked() {
                    app.fab_expanded = !app.fab_expanded;
                }
            });
        });
}

fn render_speed_dial_row(
    ui: &mut egui::Ui,
    label: &str,
    icon: MaterialIcon,
    tint: Color32,
) -> bool {
    let mut clicked = false;
    ui.horizontal(|ui| {
        let label_resp = egui::Frame::none()
            .fill(OBSIDIAN_SURFACE_HIGHEST)
            .stroke(Stroke::new(1.0_f32, OBSIDIAN_OUTLINE))
            .rounding(Rounding::same(10.0))
            .inner_margin(egui::Margin::symmetric(12.0, 8.0))
            .show(ui, |ui| {
                ui.label(egui::RichText::new(label).size(13.0).strong().color(TEXT_CHALK));
            })
            .response
            .interact(Sense::click());
        if label_resp.clicked() {
            clicked = true;
        }

        ui.add_space(4.0);

        let (btn_rect, btn_resp) = ui.allocate_exact_size(Vec2::splat(42.0), Sense::click());
        let bg = if btn_resp.hovered() {
            OBSIDIAN_SURFACE_ELEVATED
        } else {
            OBSIDIAN_SURFACE_HIGHEST
        };
        ui.painter()
            .rect(btn_rect, Rounding::same(14.0), bg, Stroke::new(1.0_f32, OBSIDIAN_OUTLINE));
        let icon_rect = Rect::from_center_size(btn_rect.center(), Vec2::splat(20.0));
        paint_icon_in_rect(ui.painter(), icon, icon_rect, tint);
        if btn_resp.clicked() {
            clicked = true;
        }
    });
    clicked
}

pub fn category_color(category: VaultCategory) -> Color32 {
    match category {
        VaultCategory::Account => VAULT_EMERALD,
        VaultCategory::Note => NOTE_VIOLET,
        VaultCategory::File => FILE_BLUE,
    }
}

pub fn category_icon(category: VaultCategory) -> MaterialIcon {
    match category {
        VaultCategory::Account => MaterialIcon::Key,
        VaultCategory::Note => MaterialIcon::Note,
        VaultCategory::File => MaterialIcon::FolderZip,
    }
}
