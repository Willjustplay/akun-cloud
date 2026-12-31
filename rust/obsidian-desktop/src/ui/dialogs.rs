use crate::app::{
    format_file_size, format_timestamp, parse_tags_csv, ActiveModal, ObsidianDesktopApp,
};
use crate::theme::{
    action_button_with_icon, danger_button, display_font, elevated_card_frame, ghost_icon_button,
    material_switch, obsidian_emblem, password_strength_meter, primary_button, secondary_button,
    status_pill, sync_status_badge, with_alpha, DANGER_CRIMSON, OBSIDIAN_BG, OBSIDIAN_OUTLINE,
    OBSIDIAN_SURFACE_ELEVATED, ON_PRIMARY, SYNC_CYAN, TEXT_CHALK, TEXT_MUTED, VAULT_EMERALD,
    WARNING_AMBER,
};
use crate::ui::dashboard::{category_color, category_icon};
use crate::ui::icons::{draw_icon, paint_icon_in_rect, MaterialIcon};
use eframe::egui::{self, Color32, Rect, Rounding, Sense, Stroke, Vec2};
use obsidian_core::models::{AccountPayload, DecryptedItemData, NotePayload, SyncStatus};
use obsidian_core::vault::VaultService;

pub fn render_active_modal(app: &mut ObsidianDesktopApp, ctx: &egui::Context) {
    match &app.active_modal {
        ActiveModal::None => return,
        ActiveModal::ViewDetail { .. } => render_detail_modal(app, ctx),
        ActiveModal::EditAccount(_) => render_account_editor_modal(app, ctx),
        ActiveModal::EditNote(_) => render_note_editor_modal(app, ctx),
        ActiveModal::EditFile(_) => render_file_editor_modal(app, ctx),
        ActiveModal::LoginQr(_) => render_login_qr_modal(app, ctx),
        ActiveModal::ChangeMasterPassword { .. } => render_change_password_modal(app, ctx),
        ActiveModal::ConfirmLogout => render_logout_confirm_modal(app, ctx),
    }
}

fn render_detail_modal(app: &mut ObsidianDesktopApp, ctx: &egui::Context) {
    let (item_id, mut show_secret) = match &app.active_modal {
        ActiveModal::ViewDetail {
            item_id,
            show_secret,
        } => (item_id.clone(), *show_secret),
        _ => return,
    };

    let Some(item) = app.items.iter().find(|i| i.id == item_id).cloned() else {
        app.active_modal = ActiveModal::None;
        return;
    };

    let mut open = true;
    let mut close_clicked = false;
    let mut trigger_edit = false;
    let mut trigger_delete = false;
    let mut trigger_copy: Option<(String, String)> = None;
    let mut trigger_conflict: Option<bool> = None;

    egui::Window::new(item.title())
        .open(&mut open)
        .collapsible(false)
        .resizable(true)
        .default_width(540.0)
        .anchor(egui::Align2::CENTER_CENTER, Vec2::ZERO)
        .show(ctx, |ui| {
            // Top category tile + sync badge + timestamp matching Android Detail header
            ui.horizontal(|ui| {
                let cat_color = category_color(item.category);
                let (tile_rect, _) = ui.allocate_exact_size(Vec2::splat(38.0), Sense::hover());
                ui.painter().rect_filled(
                    tile_rect,
                    Rounding::same(11.0),
                    with_alpha(cat_color, 36),
                );
                paint_icon_in_rect(
                    ui.painter(),
                    category_icon(item.category),
                    Rect::from_center_size(tile_rect.center(), Vec2::splat(20.0)),
                    cat_color,
                );
                ui.add_space(6.0);
                ui.vertical(|ui| {
                    ui.horizontal(|ui| {
                        status_pill(ui, item.category.display_label(), cat_color);
                        sync_status_badge(ui, item.sync_status);
                    });
                    ui.add_space(2.0);
                    ui.label(
                        egui::RichText::new(format!(
                            "Updated {}",
                            format_timestamp(item.updated_at)
                        ))
                        .size(11.5)
                        .color(TEXT_MUTED),
                    );
                });
            });

            if item.sync_status == SyncStatus::Conflict {
                ui.add_space(10.0);
                elevated_card_frame(DANGER_CRIMSON).show(ui, |ui| {
                    ui.set_min_width(ui.available_width());
                    ui.horizontal(|ui| {
                        draw_icon(ui, MaterialIcon::Warning, 18.0, DANGER_CRIMSON);
                        ui.label(
                            egui::RichText::new("Sync Conflict Detected")
                                .strong()
                                .color(DANGER_CRIMSON),
                        );
                    });
                    ui.label(
                        egui::RichText::new(
                            "This record was modified both locally and remotely on GitHub.",
                        )
                        .size(12.0)
                        .color(TEXT_MUTED),
                    );
                    ui.add_space(8.0);
                    ui.horizontal(|ui| {
                        if ui.add(primary_button("Keep Local Version")).clicked() {
                            trigger_conflict = Some(true);
                        }
                        if ui
                            .add(secondary_button("Use Remote GitHub Version"))
                            .clicked()
                        {
                            trigger_conflict = Some(false);
                        }
                    });
                });
            }

            ui.add_space(12.0);
            match &item.data {
                DecryptedItemData::Account(a) => {
                    render_detail_row(ui, "Username / Email", &a.username, false, &mut trigger_copy);
                    ui.add_space(8.0);
                    ui.label(egui::RichText::new("Password").size(12.0).color(TEXT_MUTED));
                    ui.add_space(4.0);
                    egui::Frame::none()
                        .fill(OBSIDIAN_BG)
                        .stroke(Stroke::new(1.0_f32, OBSIDIAN_OUTLINE))
                        .rounding(Rounding::same(12.0))
                        .inner_margin(egui::Margin::symmetric(12.0, 8.0))
                        .show(ui, |ui| {
                            ui.set_min_width(ui.available_width());
                            ui.horizontal(|ui| {
                                let shown = if show_secret {
                                    a.password.clone()
                                } else {
                                    "•".repeat(a.password.chars().count().clamp(8, 24))
                                };
                                ui.label(
                                    egui::RichText::new(shown)
                                        .monospace()
                                        .size(15.0)
                                        .strong()
                                        .color(VAULT_EMERALD),
                                );
                                ui.with_layout(
                                    egui::Layout::right_to_left(egui::Align::Center),
                                    |ui| {
                                        if ghost_icon_button(
                                            ui,
                                            MaterialIcon::Copy,
                                            VAULT_EMERALD,
                                            "Copy password",
                                        )
                                        .clicked()
                                        {
                                            trigger_copy = Some((
                                                a.password.clone(),
                                                "Password copied to clipboard.".into(),
                                            ));
                                        }
                                        if ghost_icon_button(
                                            ui,
                                            MaterialIcon::Visibility,
                                            if show_secret { SYNC_CYAN } else { TEXT_MUTED },
                                            if show_secret { "Hide password" } else { "Reveal password" },
                                        )
                                        .clicked()
                                        {
                                            show_secret = !show_secret;
                                        }
                                    },
                                );
                            });
                        });
                    if !a.url.is_empty() {
                        ui.add_space(8.0);
                        ui.label(
                            egui::RichText::new("Website URL")
                                .size(12.0)
                                .color(TEXT_MUTED),
                        );
                        ui.horizontal(|ui| {
                            ui.label(egui::RichText::new(&a.url).color(SYNC_CYAN));
                            ui.with_layout(
                                egui::Layout::right_to_left(egui::Align::Center),
                                |ui| {
                                    if ui.add(secondary_button("Open")).clicked() {
                                        let _ = open::that(&a.url);
                                    }
                                },
                            );
                        });
                    }
                    if !a.notes.is_empty() {
                        ui.add_space(8.0);
                        ui.label(egui::RichText::new("Notes").size(12.0).color(TEXT_MUTED));
                        ui.label(egui::RichText::new(&a.notes).color(TEXT_CHALK));
                    }
                }
                DecryptedItemData::Note(n) => {
                    ui.label(
                        egui::RichText::new("Secure Note Content")
                            .size(12.0)
                            .color(TEXT_MUTED),
                    );
                    ui.add_space(4.0);
                    egui::Frame::none()
                        .fill(OBSIDIAN_BG)
                        .stroke(Stroke::new(1.0_f32, OBSIDIAN_OUTLINE))
                        .rounding(Rounding::same(12.0))
                        .inner_margin(egui::Margin::same(12.0))
                        .show(ui, |ui| {
                            ui.set_min_width(ui.available_width());
                            egui::ScrollArea::vertical().max_height(240.0).show(ui, |ui| {
                                ui.label(
                                    egui::RichText::new(&n.content)
                                        .monospace()
                                        .color(TEXT_CHALK),
                                );
                            });
                        });
                    ui.add_space(8.0);
                    let w = ui.available_width();
                    if action_button_with_icon(
                        ui,
                        "Copy Note",
                        MaterialIcon::Copy,
                        w,
                        42.0,
                        OBSIDIAN_SURFACE_ELEVATED,
                        OBSIDIAN_OUTLINE,
                        TEXT_CHALK,
                        true,
                    )
                    .clicked()
                    {
                        trigger_copy = Some((n.content.clone(), "Note copied to clipboard.".into()));
                    }
                }
                DecryptedItemData::File(f) => {
                    egui::Frame::none()
                        .fill(OBSIDIAN_BG)
                        .stroke(Stroke::new(1.0_f32, OBSIDIAN_OUTLINE))
                        .rounding(Rounding::same(12.0))
                        .inner_margin(egui::Margin::same(12.0))
                        .show(ui, |ui| {
                            ui.set_min_width(ui.available_width());
                            ui.horizontal(|ui| {
                                draw_icon(ui, MaterialIcon::FolderZip, 20.0, SYNC_CYAN);
                                ui.add_space(6.0);
                                ui.vertical(|ui| {
                                    ui.label(
                                        egui::RichText::new(&f.file_name)
                                            .monospace()
                                            .strong()
                                            .color(TEXT_CHALK),
                                    );
                                    ui.label(
                                        egui::RichText::new(format!(
                                            "{} · {}",
                                            f.mime_type,
                                            format_file_size(f.file_size_bytes)
                                        ))
                                        .size(12.0)
                                        .color(TEXT_MUTED),
                                    );
                                });
                            });
                        });
                    if !f.notes.is_empty() {
                        ui.add_space(8.0);
                        ui.label(egui::RichText::new(&f.notes).color(TEXT_MUTED));
                    }
                    ui.add_space(10.0);
                    let w = ui.available_width();
                    if action_button_with_icon(
                        ui,
                        "Decrypt & Export File…",
                        MaterialIcon::CloudDownload,
                        w,
                        46.0,
                        VAULT_EMERALD,
                        Color32::TRANSPARENT,
                        ON_PRIMARY,
                        true,
                    )
                    .clicked()
                    {
                        if let Some(dest) = rfd::FileDialog::new()
                            .set_title("Export Decrypted File")
                            .set_file_name(&f.file_name)
                            .save_file()
                        {
                            match VaultService::decode_file_bytes(f).and_then(|bytes| {
                                std::fs::write(&dest, bytes).map_err(|e| {
                                    obsidian_core::VaultError::Storage(format!("Write failed: {e}"))
                                })
                            }) {
                                Ok(()) => {
                                    trigger_copy = Some((
                                        String::new(),
                                        format!("Exported decrypted file to {}", dest.display()),
                                    ))
                                }
                                Err(e) => {
                                    trigger_copy = Some((String::new(), format!("ERR:{e}")))
                                }
                            }
                        }
                    }
                }
            }

            if !item.tags().is_empty() {
                ui.add_space(10.0);
                ui.horizontal_wrapped(|ui| {
                    for tag in item.tags() {
                        status_pill(ui, &format!("#{tag}"), TEXT_MUTED);
                    }
                });
            }

            ui.add_space(14.0);
            ui.separator();
            ui.add_space(8.0);
            ui.horizontal(|ui| {
                if ui.add(primary_button("Edit")).clicked() {
                    trigger_edit = true;
                }
                if ui.add(danger_button("Delete")).clicked() {
                    trigger_delete = true;
                }
                ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                    if ui.add(secondary_button("Close")).clicked() {
                        close_clicked = true;
                    }
                });
            });
        });

    if let Some((text, notice)) = trigger_copy {
        if let Some(err) = notice.strip_prefix("ERR:") {
            app.show_toast(err, true);
        } else if text.is_empty() {
            app.show_toast(notice, false);
        } else {
            app.copy_to_clipboard(ctx, &text, &notice);
        }
    }

    if let Some(keep_local) = trigger_conflict {
        let resolve_res = app
            .service
            .lock()
            .map_err(|_| "Internal lock error".to_string())
            .and_then(|svc| {
                svc.resolve_conflict(&item_id, keep_local)
                    .map_err(|e| e.to_string())
            });
        match resolve_res {
            Ok(()) => {
                app.show_toast(
                    if keep_local {
                        "Conflict resolved: keeping local copy (Push to update GitHub)."
                    } else {
                        "Conflict resolved: applied remote GitHub copy."
                    },
                    false,
                );
            }
            Err(e) => app.show_toast(e, true),
        }
        app.refresh_snapshot();
    }

    if trigger_edit {
        app.open_edit_item_modal(&item);
    } else if trigger_delete {
        if let Ok(svc) = app.service.lock() {
            let _ = svc.delete_item(&item_id);
        }
        app.active_modal = ActiveModal::None;
        app.refresh_snapshot();
        app.show_toast("Record marked for deletion.", false);
    } else if !open || close_clicked {
        app.active_modal = ActiveModal::None;
    } else if let ActiveModal::ViewDetail {
        show_secret: ss, ..
    } = &mut app.active_modal
    {
        *ss = show_secret;
    }
}

fn render_detail_row(
    ui: &mut egui::Ui,
    label: &str,
    value: &str,
    mono: bool,
    copy_out: &mut Option<(String, String)>,
) {
    if value.is_empty() {
        return;
    }
    ui.label(egui::RichText::new(label).size(12.0).color(TEXT_MUTED));
    ui.add_space(2.0);
    egui::Frame::none()
        .fill(OBSIDIAN_BG)
        .stroke(Stroke::new(1.0_f32, OBSIDIAN_OUTLINE))
        .rounding(Rounding::same(12.0))
        .inner_margin(egui::Margin::symmetric(12.0, 6.0))
        .show(ui, |ui| {
            ui.set_min_width(ui.available_width());
            ui.horizontal(|ui| {
                let rt = egui::RichText::new(value).color(TEXT_CHALK);
                ui.label(if mono { rt.monospace() } else { rt });
                ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                    if ghost_icon_button(ui, MaterialIcon::Copy, TEXT_MUTED, "Copy value").clicked()
                    {
                        *copy_out = Some((value.to_string(), format!("{label} copied.")));
                    }
                });
            });
        });
}

fn render_favorite_switch_row(ui: &mut egui::Ui, is_favorite: &mut bool) {
    ui.add_space(6.0);
    ui.horizontal(|ui| {
        draw_icon(
            ui,
            if *is_favorite {
                MaterialIcon::StarFilled
            } else {
                MaterialIcon::StarOutline
            },
            18.0,
            if *is_favorite {
                WARNING_AMBER
            } else {
                TEXT_MUTED
            },
        );
        ui.add_space(6.0);
        ui.label(
            egui::RichText::new("Mark as Favorite")
                .size(13.5)
                .color(TEXT_CHALK),
        );
        ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
            material_switch(ui, is_favorite);
        });
    });
}

fn render_account_editor_modal(app: &mut ObsidianDesktopApp, ctx: &egui::Context) {
    let mut open = true;
    let mut close_clicked = false;
    let mut save_clicked = false;
    let mut gen_clicked = false;

    if let ActiveModal::EditAccount(state) = &mut app.active_modal {
        let title = if state.existing_id.is_some() {
            "Edit Encrypted Account"
        } else {
            "New Encrypted Account"
        };
        egui::Window::new(title)
            .open(&mut open)
            .collapsible(false)
            .default_width(500.0)
            .anchor(egui::Align2::CENTER_CENTER, Vec2::ZERO)
            .show(ctx, |ui| {
                ui.label(egui::RichText::new("Title *").size(12.0).color(TEXT_MUTED));
                ui.add_sized(
                    Vec2::new(ui.available_width(), 38.0),
                    egui::TextEdit::singleline(&mut state.title).hint_text("e.g. GitHub, Gmail…"),
                );
                ui.add_space(6.0);
                ui.label(
                    egui::RichText::new("Username / Email")
                        .size(12.0)
                        .color(TEXT_MUTED),
                );
                ui.add_sized(
                    Vec2::new(ui.available_width(), 38.0),
                    egui::TextEdit::singleline(&mut state.username).hint_text("user@example.com"),
                );
                ui.add_space(6.0);
                ui.label(egui::RichText::new("Password").size(12.0).color(TEXT_MUTED));
                ui.horizontal(|ui| {
                    let input_w = (ui.available_width() - 80.0).max(160.0);
                    ui.add_sized(
                        Vec2::new(input_w, 38.0),
                        egui::TextEdit::singleline(&mut state.password)
                            .font(egui::TextStyle::Monospace)
                            .password(!state.show_password)
                            .hint_text("Secret password"),
                    );
                    if ghost_icon_button(
                        ui,
                        MaterialIcon::Visibility,
                        if state.show_password {
                            VAULT_EMERALD
                        } else {
                            TEXT_MUTED
                        },
                        if state.show_password { "Hide" } else { "Show" },
                    )
                    .clicked()
                    {
                        state.show_password = !state.show_password;
                    }
                    if ghost_icon_button(
                        ui,
                        MaterialIcon::Refresh,
                        SYNC_CYAN,
                        "Generate strong 20-char password",
                    )
                    .clicked()
                    {
                        gen_clicked = true;
                    }
                });
                password_strength_meter(ui, &state.password);
                ui.add_space(6.0);
                ui.label(
                    egui::RichText::new("Website URL")
                        .size(12.0)
                        .color(TEXT_MUTED),
                );
                ui.add_sized(
                    Vec2::new(ui.available_width(), 38.0),
                    egui::TextEdit::singleline(&mut state.url).hint_text("https://…"),
                );
                ui.add_space(6.0);
                ui.label(
                    egui::RichText::new("Tags (comma separated)")
                        .size(12.0)
                        .color(TEXT_MUTED),
                );
                ui.add_sized(
                    Vec2::new(ui.available_width(), 38.0),
                    egui::TextEdit::singleline(&mut state.tags_raw)
                        .hint_text("work, email, finance"),
                );
                ui.add_space(6.0);
                ui.label(egui::RichText::new("Notes").size(12.0).color(TEXT_MUTED));
                ui.add_sized(
                    Vec2::new(ui.available_width(), 72.0),
                    egui::TextEdit::multiline(&mut state.notes),
                );
                render_favorite_switch_row(ui, &mut state.is_favorite);

                ui.add_space(14.0);
                ui.horizontal(|ui| {
                    if ui.add(primary_button("Save Account")).clicked() {
                        save_clicked = true;
                    }
                    if ui.add(secondary_button("Cancel")).clicked() {
                        close_clicked = true;
                    }
                });
            });

        if gen_clicked {
            state.password =
                obsidian_core::crypto::generate_password(20, true, true, true, true, true);
            state.show_password = true;
        }
    }

    if save_clicked {
        if let ActiveModal::EditAccount(state) = &app.active_modal {
            let payload = AccountPayload {
                title: state.title.clone(),
                username: state.username.clone(),
                password: state.password.clone(),
                url: state.url.clone(),
                notes: state.notes.clone(),
                tags: parse_tags_csv(&state.tags_raw),
                is_favorite: state.is_favorite,
            };
            let existing = state.existing_id.clone();
            let res = app
                .service
                .lock()
                .map_err(|_| "Lock error".to_string())
                .and_then(|s| {
                    s.save_account(existing.as_deref(), payload)
                        .map_err(|e| e.to_string())
                });
            match res {
                Ok(_) => {
                    app.active_modal = ActiveModal::None;
                    app.refresh_snapshot();
                    app.show_toast("Account encrypted & saved locally.", false);
                }
                Err(e) => app.show_toast(e, true),
            }
        }
    } else if !open || close_clicked {
        app.active_modal = ActiveModal::None;
    }
}

fn render_note_editor_modal(app: &mut ObsidianDesktopApp, ctx: &egui::Context) {
    let mut open = true;
    let mut close_clicked = false;
    let mut save_clicked = false;

    if let ActiveModal::EditNote(state) = &mut app.active_modal {
        let title = if state.existing_id.is_some() {
            "Edit Secure Note"
        } else {
            "New Secure Note"
        };
        egui::Window::new(title)
            .open(&mut open)
            .collapsible(false)
            .default_width(520.0)
            .anchor(egui::Align2::CENTER_CENTER, Vec2::ZERO)
            .show(ctx, |ui| {
                ui.label(egui::RichText::new("Title *").size(12.0).color(TEXT_MUTED));
                ui.add_sized(
                    Vec2::new(ui.available_width(), 38.0),
                    egui::TextEdit::singleline(&mut state.title),
                );
                ui.add_space(6.0);
                ui.label(egui::RichText::new("Content").size(12.0).color(TEXT_MUTED));
                ui.add_sized(
                    Vec2::new(ui.available_width(), 170.0),
                    egui::TextEdit::multiline(&mut state.content).code_editor(),
                );
                ui.add_space(6.0);
                ui.label(
                    egui::RichText::new("Tags (comma separated)")
                        .size(12.0)
                        .color(TEXT_MUTED),
                );
                ui.add_sized(
                    Vec2::new(ui.available_width(), 38.0),
                    egui::TextEdit::singleline(&mut state.tags_raw),
                );
                render_favorite_switch_row(ui, &mut state.is_favorite);

                ui.add_space(14.0);
                ui.horizontal(|ui| {
                    if ui.add(primary_button("Save Note")).clicked() {
                        save_clicked = true;
                    }
                    if ui.add(secondary_button("Cancel")).clicked() {
                        close_clicked = true;
                    }
                });
            });
    }

    if save_clicked {
        if let ActiveModal::EditNote(state) = &app.active_modal {
            let payload = NotePayload {
                title: state.title.clone(),
                content: state.content.clone(),
                tags: parse_tags_csv(&state.tags_raw),
                is_favorite: state.is_favorite,
            };
            let existing = state.existing_id.clone();
            let res = app
                .service
                .lock()
                .map_err(|_| "Lock error".to_string())
                .and_then(|s| {
                    s.save_note(existing.as_deref(), payload)
                        .map_err(|e| e.to_string())
                });
            match res {
                Ok(_) => {
                    app.active_modal = ActiveModal::None;
                    app.refresh_snapshot();
                    app.show_toast("Secure Note encrypted & saved.", false);
                }
                Err(e) => app.show_toast(e, true),
            }
        }
    } else if !open || close_clicked {
        app.active_modal = ActiveModal::None;
    }
}

fn render_file_editor_modal(app: &mut ObsidianDesktopApp, ctx: &egui::Context) {
    let mut open = true;
    let mut close_clicked = false;
    let mut save_clicked = false;

    if let ActiveModal::EditFile(state) = &mut app.active_modal {
        let title = if state.existing_id.is_some() {
            "Edit Encrypted File"
        } else {
            "Encrypt & Store File"
        };
        egui::Window::new(title)
            .open(&mut open)
            .collapsible(false)
            .default_width(500.0)
            .anchor(egui::Align2::CENTER_CENTER, Vec2::ZERO)
            .show(ctx, |ui| {
                ui.horizontal(|ui| {
                    if ui.add(secondary_button("Choose File…")).clicked() {
                        if let Some(path) = rfd::FileDialog::new()
                            .set_title("Select File to Encrypt")
                            .pick_file()
                        {
                            if let Some(name) = path.file_name().and_then(|n| n.to_str()) {
                                state.file_name = name.to_string();
                                state.mime_type = infer_mime_type(name).to_string();
                                if state.title.trim().is_empty() {
                                    state.title = name.to_string();
                                }
                            }
                            if let Ok(meta) = std::fs::metadata(&path) {
                                state.file_size_bytes = meta.len() as i64;
                            }
                            state.selected_path = Some(path);
                        }
                    }
                    if !state.file_name.is_empty() {
                        ui.label(
                            egui::RichText::new(format!(
                                "{} ({})",
                                state.file_name,
                                format_file_size(state.file_size_bytes)
                            ))
                            .monospace()
                            .color(SYNC_CYAN),
                        );
                    }
                });
                ui.add_space(8.0);
                ui.label(egui::RichText::new("Title").size(12.0).color(TEXT_MUTED));
                ui.add_sized(
                    Vec2::new(ui.available_width(), 38.0),
                    egui::TextEdit::singleline(&mut state.title),
                );
                ui.add_space(6.0);
                ui.label(
                    egui::RichText::new("Tags (comma separated)")
                        .size(12.0)
                        .color(TEXT_MUTED),
                );
                ui.add_sized(
                    Vec2::new(ui.available_width(), 38.0),
                    egui::TextEdit::singleline(&mut state.tags_raw),
                );
                ui.add_space(6.0);
                ui.label(egui::RichText::new("Notes").size(12.0).color(TEXT_MUTED));
                ui.add_sized(
                    Vec2::new(ui.available_width(), 72.0),
                    egui::TextEdit::multiline(&mut state.notes),
                );
                render_favorite_switch_row(ui, &mut state.is_favorite);

                ui.add_space(14.0);
                ui.horizontal(|ui| {
                    if ui.add(primary_button("Encrypt & Save File")).clicked() {
                        save_clicked = true;
                    }
                    if ui.add(secondary_button("Cancel")).clicked() {
                        close_clicked = true;
                    }
                });
            });
    }

    if save_clicked {
        if let ActiveModal::EditFile(state) = &app.active_modal {
            const MAX_VAULT_FILE_BYTES: u64 = 15 * 1024 * 1024;
            let raw_bytes = match &state.selected_path {
                Some(path) => {
                    if let Ok(meta) = std::fs::metadata(path) {
                        if meta.len() > MAX_VAULT_FILE_BYTES {
                            app.show_toast("File exceeds 15 MB GitHub vault limit.", true);
                            return;
                        }
                    }
                    match std::fs::read(path) {
                        Ok(bytes) => {
                            if bytes.len() as u64 > MAX_VAULT_FILE_BYTES {
                                app.show_toast("File exceeds 15 MB GitHub vault limit.", true);
                                return;
                            }
                            Some(bytes)
                        }
                        Err(e) => {
                            app.show_toast(format!("Unable to read file: {e}"), true);
                            return;
                        }
                    }
                }
                None => None,
            };

            let res = app
                .service
                .lock()
                .map_err(|_| "Lock error".to_string())
                .and_then(|s| {
                    s.save_file(
                        state.existing_id.as_deref(),
                        state.title.clone(),
                        state.file_name.clone(),
                        state.mime_type.clone(),
                        raw_bytes.as_deref(),
                        state.existing_base64.clone(),
                        state.file_size_bytes,
                        state.notes.clone(),
                        parse_tags_csv(&state.tags_raw),
                        state.is_favorite,
                    )
                    .map_err(|e| e.to_string())
                });
            match res {
                Ok(_) => {
                    app.active_modal = ActiveModal::None;
                    app.refresh_snapshot();
                    app.show_toast("File encrypted & saved locally.", false);
                }
                Err(e) => app.show_toast(e, true),
            }
        }
    } else if !open || close_clicked {
        app.active_modal = ActiveModal::None;
    }
}

fn render_login_qr_modal(app: &mut ObsidianDesktopApp, ctx: &egui::Context) {
    let mut open = true;
    let mut close_clicked = false;
    let mut save_png_payload: Option<String> = None;

    let logo = app.logo_texture.clone();
    if let ActiveModal::LoginQr(state) = &app.active_modal {
        egui::Window::new("Encrypted Login QR")
            .open(&mut open)
            .collapsible(false)
            .resizable(false)
            .default_width(400.0)
            .anchor(egui::Align2::CENTER_CENTER, Vec2::ZERO)
            .show(ctx, |ui| {
                ui.vertical_centered(|ui| {
                    obsidian_emblem(ui, logo.as_ref(), 44.0, true);
                    ui.add_space(4.0);
                    ui.label(
                        egui::RichText::new("ObsidianVault Login QR")
                            .font(display_font(19.0))
                            .strong()
                            .color(TEXT_CHALK),
                    );
                    ui.add_space(4.0);
                    status_pill(ui, "AES-256-GCM · MASTER PASSWORD REQUIRED", VAULT_EMERALD);
                    ui.add_space(6.0);
                    ui.label(
                        egui::RichText::new(&state.repo_label)
                            .monospace()
                            .size(12.5)
                            .color(SYNC_CYAN),
                    );
                    ui.add_space(12.0);

                    // White high-contrast frame for reliable Android camera scanning
                    egui::Frame::none()
                        .fill(Color32::WHITE)
                        .stroke(Stroke::new(2.0_f32, VAULT_EMERALD))
                        .rounding(Rounding::same(16.0))
                        .inner_margin(egui::Margin::same(12.0))
                        .show(ui, |ui| {
                            if let Some(tex) = &state.qr_texture {
                                ui.add(
                                    egui::Image::new(tex).fit_to_exact_size(Vec2::splat(248.0)),
                                );
                            }
                        });

                    ui.add_space(10.0);
                    ui.label(
                        egui::RichText::new(
                            "Scan directly with ObsidianVault Android or save as a PNG recovery card to log in on any Windows/Android device.",
                        )
                        .size(12.0)
                        .color(TEXT_MUTED),
                    );

                    if let Some((msg, is_err)) = &state.save_status {
                        ui.add_space(6.0);
                        ui.label(
                            egui::RichText::new(msg)
                                .size(12.0)
                                .color(if *is_err {
                                    DANGER_CRIMSON
                                } else {
                                    VAULT_EMERALD
                                }),
                        );
                    }

                    ui.add_space(12.0);
                    let w = ui.available_width();
                    if action_button_with_icon(
                        ui,
                        "Save Recovery Card PNG…",
                        MaterialIcon::QrCode,
                        w,
                        46.0,
                        VAULT_EMERALD,
                        Color32::TRANSPARENT,
                        ON_PRIMARY,
                        true,
                    )
                    .clicked()
                    {
                        save_png_payload = Some(state.payload.clone());
                    }
                    ui.add_space(6.0);
                    if ui
                        .add_sized(Vec2::new(w, 40.0), secondary_button("Close"))
                        .clicked()
                    {
                        close_clicked = true;
                    }
                });
            });
    }

    if let Some(payload) = save_png_payload {
        app.save_recovery_card_png_dialog(&payload);
    }
    if !open || close_clicked {
        app.active_modal = ActiveModal::None;
    }
}

fn render_change_password_modal(app: &mut ObsidianDesktopApp, ctx: &egui::Context) {
    let mut open = true;
    let mut close_clicked = false;
    let mut submit: Option<(String, String, String)> = None;

    if let ActiveModal::ChangeMasterPassword {
        current,
        next,
        confirm,
        error,
    } = &mut app.active_modal
    {
        egui::Window::new("Rotate Master Password")
            .open(&mut open)
            .collapsible(false)
            .default_width(440.0)
            .anchor(egui::Align2::CENTER_CENTER, Vec2::ZERO)
            .show(ctx, |ui| {
                ui.label(
                    egui::RichText::new(
                        "All local records will be re-encrypted with a fresh AES-256-GCM key and marked Pending Push for GitHub.",
                    )
                    .size(12.5)
                    .color(TEXT_MUTED),
                );
                ui.add_space(10.0);
                ui.label(
                    egui::RichText::new("Current Master Password")
                        .size(12.0)
                        .color(TEXT_MUTED),
                );
                ui.add_sized(
                    Vec2::new(ui.available_width(), 38.0),
                    egui::TextEdit::singleline(current).password(true),
                );
                ui.add_space(6.0);
                ui.label(
                    egui::RichText::new("New Master Password (min 8 chars)")
                        .size(12.0)
                        .color(TEXT_MUTED),
                );
                ui.add_sized(
                    Vec2::new(ui.available_width(), 38.0),
                    egui::TextEdit::singleline(next).password(true),
                );
                password_strength_meter(ui, next);
                ui.add_space(6.0);
                ui.label(
                    egui::RichText::new("Confirm New Master Password")
                        .size(12.0)
                        .color(TEXT_MUTED),
                );
                ui.add_sized(
                    Vec2::new(ui.available_width(), 38.0),
                    egui::TextEdit::singleline(confirm).password(true),
                );

                if let Some(err) = error {
                    ui.add_space(6.0);
                    ui.label(egui::RichText::new(err.as_str()).color(DANGER_CRIMSON));
                }

                ui.add_space(14.0);
                ui.horizontal(|ui| {
                    if ui
                        .add_enabled(!app.is_busy, primary_button("Re-Encrypt Vault"))
                        .clicked()
                    {
                        submit = Some((current.clone(), next.clone(), confirm.clone()));
                    }
                    if ui
                        .add_enabled(!app.is_busy, secondary_button("Cancel"))
                        .clicked()
                    {
                        close_clicked = true;
                    }
                });
            });
    }

    if let Some((c, n, cf)) = submit {
        app.action_change_master_password(ctx, c, n, cf);
    } else if !open || close_clicked {
        app.active_modal = ActiveModal::None;
    }
}

fn render_logout_confirm_modal(app: &mut ObsidianDesktopApp, ctx: &egui::Context) {
    let mut open = true;
    let mut close_clicked = false;
    let mut confirm_logout = false;

    egui::Window::new("Logout Account & Repository?")
        .open(&mut open)
        .collapsible(false)
        .resizable(false)
        .default_width(440.0)
        .anchor(egui::Align2::CENTER_CENTER, Vec2::ZERO)
        .show(ctx, |ui| {
            ui.horizontal(|ui| {
                draw_icon(ui, MaterialIcon::Logout, 22.0, DANGER_CRIMSON);
                ui.add_space(6.0);
                ui.label(
                    egui::RichText::new("Disconnect & Wipe Local Vault")
                        .font(display_font(17.0))
                        .strong()
                        .color(TEXT_CHALK),
                );
            });
            ui.add_space(8.0);
            if app.github_config.is_configured() {
                status_pill(ui, &app.github_config.repo_label(), SYNC_CYAN);
                ui.add_space(8.0);
            }
            ui.label(
                egui::RichText::new(
                    "Logging out will wipe the local encrypted database, GitHub token, and Master Key from this PC and return to the login screen.",
                )
                .size(13.0)
                .color(TEXT_CHALK),
            );
            ui.add_space(6.0);
            ui.label(
                egui::RichText::new(
                    "Your encrypted data stored in GitHub remains intact and can be restored anytime via GitHub Login or Encrypted Login QR.",
                )
                .size(12.0)
                .color(TEXT_MUTED),
            );

            let pending = app.pending_counts.total_pending();
            if pending > 0 {
                ui.add_space(10.0);
                elevated_card_frame(WARNING_AMBER).show(ui, |ui| {
                    ui.set_min_width(ui.available_width());
                    ui.horizontal(|ui| {
                        draw_icon(ui, MaterialIcon::Warning, 18.0, WARNING_AMBER);
                        ui.label(
                            egui::RichText::new(format!(
                                "Warning: You have {pending} unsynced local change(s). Push to GitHub first or they will be lost!"
                            ))
                            .size(12.5)
                            .strong()
                            .color(WARNING_AMBER),
                        );
                    });
                });
            }

            ui.add_space(14.0);
            ui.horizontal(|ui| {
                if ui.add(danger_button("Yes, Logout & Clear Local")).clicked() {
                    confirm_logout = true;
                }
                if ui.add(secondary_button("Cancel")).clicked() {
                    close_clicked = true;
                }
            });
        });

    if confirm_logout {
        app.logout_account_and_repository();
    } else if !open || close_clicked {
        app.active_modal = ActiveModal::None;
    }
}

fn infer_mime_type(file_name: &str) -> &'static str {
    let ext = file_name
        .rsplit('.')
        .next()
        .map(str::to_ascii_lowercase)
        .unwrap_or_default();
    match ext.as_str() {
        "txt" | "log" | "env" | "ini" | "cfg" => "text/plain",
        "md" => "text/markdown",
        "json" => "application/json",
        "pdf" => "application/pdf",
        "png" => "image/png",
        "jpg" | "jpeg" => "image/jpeg",
        "webp" => "image/webp",
        "gif" => "image/gif",
        "zip" => "application/zip",
        "pem" | "crt" | "cer" | "key" => "application/x-pem-file",
        _ => "application/octet-stream",
    }
}
