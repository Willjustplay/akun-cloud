use eframe::egui::{self, Color32, Painter, Pos2, Rect, Rounding, Stroke, Vec2};
use std::f32::consts::TAU;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum MaterialIcon {
    Shield,
    Key,
    Note,
    FolderZip,
    CloudSync,
    CloudUpload,
    CloudDownload,
    CloudDone,
    Lock,
    QrCode,
    Search,
    StarFilled,
    StarOutline,
    Copy,
    Refresh,
    Add,
    Close,
    Tune,
    Logout,
    Security,
    Timer,
    CheckCircle,
    Warning,
    Password,
    ChevronDown,
    ChevronUp,
    Visibility,
}

/// Allocates a square icon slot and paints a crisp vector Material-style icon using `egui::Painter`.
pub fn draw_icon(ui: &mut egui::Ui, icon: MaterialIcon, size: f32, color: Color32) -> egui::Response {
    let (rect, response) = ui.allocate_exact_size(Vec2::splat(size), egui::Sense::hover());
    paint_icon_in_rect(ui.painter(), icon, rect, color);
    response
}

pub fn paint_icon_in_rect(painter: &Painter, icon: MaterialIcon, rect: Rect, color: Color32) {
    let s = rect.width().min(rect.height());
    let c = rect.center();
    let sw = (s * 0.095).max(1.4_f32);
    let stroke = Stroke::new(sw, color);
    let thin = Stroke::new((s * 0.075).max(1.2_f32), color);

    let pt = |nx: f32, ny: f32| Pos2::new(rect.left() + nx * rect.width(), rect.top() + ny * rect.height());

    match icon {
        MaterialIcon::Shield => {
            let pts = vec![
                pt(0.50, 0.10),
                pt(0.84, 0.24),
                pt(0.82, 0.54),
                pt(0.68, 0.78),
                pt(0.50, 0.90),
                pt(0.32, 0.78),
                pt(0.18, 0.54),
                pt(0.16, 0.24),
            ];
            painter.add(egui::Shape::convex_polygon(
                pts.clone(),
                Color32::from_rgba_unmultiplied(color.r(), color.g(), color.b(), 36),
                stroke,
            ));
            // Inner check
            painter.line_segment([pt(0.36, 0.52), pt(0.46, 0.62)], stroke);
            painter.line_segment([pt(0.46, 0.62), pt(0.65, 0.40)], stroke);
        }
        MaterialIcon::Key => {
            let head = pt(0.33, 0.50);
            let r = s * 0.19;
            painter.circle_stroke(head, r, stroke);
            painter.line_segment([Pos2::new(head.x + r, head.y), pt(0.88, 0.50)], stroke);
            painter.line_segment([pt(0.70, 0.50), pt(0.70, 0.67)], stroke);
            painter.line_segment([pt(0.84, 0.50), pt(0.84, 0.65)], stroke);
        }
        MaterialIcon::Note => {
            let doc = Rect::from_min_max(pt(0.20, 0.12), pt(0.80, 0.88));
            painter.rect_stroke(doc, Rounding::same(s * 0.12), stroke);
            painter.line_segment([pt(0.33, 0.36), pt(0.67, 0.36)], thin);
            painter.line_segment([pt(0.33, 0.52), pt(0.67, 0.52)], thin);
            painter.line_segment([pt(0.33, 0.68), pt(0.56, 0.68)], thin);
        }
        MaterialIcon::FolderZip => {
            let body = Rect::from_min_max(pt(0.12, 0.30), pt(0.88, 0.82));
            painter.rect_stroke(body, Rounding::same(s * 0.12), stroke);
            let tab = Rect::from_min_max(pt(0.12, 0.20), pt(0.46, 0.34));
            painter.rect_filled(tab, Rounding::same(s * 0.08), color);
            // Zip teeth
            for step in 0..3 {
                let y = 0.42 + step as f32 * 0.12;
                let x = if step % 2 == 0 { 0.45 } else { 0.52 };
                painter.rect_filled(
                    Rect::from_min_size(pt(x, y), Vec2::new(s * 0.09, s * 0.07)),
                    Rounding::same(1.0),
                    color,
                );
            }
        }
        MaterialIcon::CloudSync | MaterialIcon::CloudDone => {
            draw_cloud_outline(painter, rect, stroke);
            if icon == MaterialIcon::CloudDone {
                painter.line_segment([pt(0.38, 0.57), pt(0.47, 0.66)], thin);
                painter.line_segment([pt(0.47, 0.66), pt(0.63, 0.48)], thin);
            } else {
                // Dual sync arrows inside cloud
                painter.line_segment([pt(0.38, 0.54), pt(0.62, 0.54)], thin);
                painter.line_segment([pt(0.56, 0.48), pt(0.62, 0.54)], thin);
                painter.line_segment([pt(0.38, 0.65), pt(0.62, 0.65)], thin);
                painter.line_segment([pt(0.44, 0.71), pt(0.38, 0.65)], thin);
            }
        }
        MaterialIcon::CloudUpload => {
            draw_cloud_outline(painter, rect, stroke);
            painter.line_segment([pt(0.50, 0.74), pt(0.50, 0.44)], stroke);
            painter.line_segment([pt(0.38, 0.55), pt(0.50, 0.43)], stroke);
            painter.line_segment([pt(0.62, 0.55), pt(0.50, 0.43)], stroke);
        }
        MaterialIcon::CloudDownload => {
            draw_cloud_outline(painter, rect, stroke);
            painter.line_segment([pt(0.50, 0.42), pt(0.50, 0.72)], stroke);
            painter.line_segment([pt(0.38, 0.60), pt(0.50, 0.72)], stroke);
            painter.line_segment([pt(0.62, 0.60), pt(0.50, 0.72)], stroke);
        }
        MaterialIcon::Lock => {
            let body = Rect::from_min_max(pt(0.20, 0.45), pt(0.80, 0.88));
            painter.rect_stroke(body, Rounding::same(s * 0.12), stroke);
            // Shackle arch
            let shackle = Rect::from_min_max(pt(0.31, 0.14), pt(0.69, 0.48));
            painter.rect_stroke(shackle, Rounding { nw: s * 0.19, ne: s * 0.19, sw: 0.0, se: 0.0 }, stroke);
            painter.circle_filled(pt(0.50, 0.66), s * 0.075, color);
        }
        MaterialIcon::QrCode => {
            let sq = |x0: f32, y0: f32, x1: f32, y1: f32| {
                painter.rect_stroke(
                    Rect::from_min_max(pt(x0, y0), pt(x1, y1)),
                    Rounding::same(s * 0.05),
                    thin,
                );
            };
            sq(0.14, 0.14, 0.44, 0.44);
            sq(0.56, 0.14, 0.86, 0.44);
            sq(0.14, 0.56, 0.44, 0.86);
            painter.rect_filled(Rect::from_min_max(pt(0.24, 0.24), pt(0.34, 0.34)), Rounding::ZERO, color);
            painter.rect_filled(Rect::from_min_max(pt(0.66, 0.24), pt(0.76, 0.34)), Rounding::ZERO, color);
            painter.rect_filled(Rect::from_min_max(pt(0.24, 0.66), pt(0.34, 0.76)), Rounding::ZERO, color);
            painter.rect_filled(Rect::from_min_max(pt(0.56, 0.56), pt(0.68, 0.68)), Rounding::ZERO, color);
            painter.rect_filled(Rect::from_min_max(pt(0.74, 0.74), pt(0.86, 0.86)), Rounding::ZERO, color);
            painter.rect_filled(Rect::from_min_max(pt(0.74, 0.56), pt(0.86, 0.65)), Rounding::ZERO, color);
        }
        MaterialIcon::Search => {
            let lens = pt(0.43, 0.43);
            let r = s * 0.25;
            painter.circle_stroke(lens, r, stroke);
            let offset = r * 0.72;
            painter.line_segment(
                [Pos2::new(lens.x + offset, lens.y + offset), pt(0.86, 0.86)],
                stroke,
            );
        }
        MaterialIcon::StarFilled | MaterialIcon::StarOutline => {
            let mut pts = Vec::with_capacity(10);
            let r_outer = s * 0.40;
            let r_inner = s * 0.17;
            for i in 0..10 {
                let angle = -TAU / 4.0 + (i as f32) * TAU / 10.0;
                let r = if i % 2 == 0 { r_outer } else { r_inner };
                pts.push(Pos2::new(c.x + r * angle.cos(), c.y + r * angle.sin()));
            }
            if icon == MaterialIcon::StarFilled {
                // Draw as triangle fan from center
                for i in 0..10 {
                    let a = pts[i];
                    let b = pts[(i + 1) % 10];
                    painter.add(egui::Shape::convex_polygon(vec![c, a, b], color, Stroke::NONE));
                }
            } else {
                painter.add(egui::Shape::closed_line(pts, thin));
            }
        }
        MaterialIcon::Copy => {
            let back = Rect::from_min_max(pt(0.18, 0.14), pt(0.66, 0.70));
            let front = Rect::from_min_max(pt(0.34, 0.30), pt(0.82, 0.86));
            painter.rect_stroke(back, Rounding::same(s * 0.10), thin);
            painter.rect_filled(front, Rounding::same(s * 0.10), Color32::from_rgb(0x13, 0x18, 0x22));
            painter.rect_stroke(front, Rounding::same(s * 0.10), stroke);
        }
        MaterialIcon::Refresh => {
            let r = s * 0.31;
            let segments = 18;
            let mut arc_pts = Vec::with_capacity(segments + 1);
            for i in 0..=segments {
                let t = (i as f32) / (segments as f32);
                let a = -0.35 + t * (TAU * 0.78);
                arc_pts.push(Pos2::new(c.x + r * a.cos(), c.y + r * a.sin()));
            }
            painter.add(egui::Shape::line(arc_pts, stroke));
            // Arrow head
            let tip = Pos2::new(c.x + r * (-0.35_f32).cos(), c.y + r * (-0.35_f32).sin());
            painter.line_segment([tip, Pos2::new(tip.x - s * 0.15, tip.y - s * 0.03)], stroke);
            painter.line_segment([tip, Pos2::new(tip.x - s * 0.02, tip.y - s * 0.17)], stroke);
        }
        MaterialIcon::Add => {
            painter.line_segment([pt(0.50, 0.18), pt(0.50, 0.82)], stroke);
            painter.line_segment([pt(0.18, 0.50), pt(0.82, 0.50)], stroke);
        }
        MaterialIcon::Close => {
            painter.line_segment([pt(0.22, 0.22), pt(0.78, 0.78)], stroke);
            painter.line_segment([pt(0.78, 0.22), pt(0.22, 0.78)], stroke);
        }
        MaterialIcon::Tune => {
            for &(y, knob_x) in &[(0.28, 0.34), (0.50, 0.66), (0.72, 0.42)] {
                painter.line_segment([pt(0.14, y), pt(0.86, y)], thin);
                painter.circle_filled(pt(knob_x, y), s * 0.09, color);
            }
        }
        MaterialIcon::Logout => {
            painter.line_segment([pt(0.18, 0.16), pt(0.50, 0.16)], stroke);
            painter.line_segment([pt(0.18, 0.16), pt(0.18, 0.84)], stroke);
            painter.line_segment([pt(0.18, 0.84), pt(0.50, 0.84)], stroke);
            painter.line_segment([pt(0.42, 0.50), pt(0.84, 0.50)], stroke);
            painter.line_segment([pt(0.68, 0.34), pt(0.84, 0.50)], stroke);
            painter.line_segment([pt(0.68, 0.66), pt(0.84, 0.50)], stroke);
        }
        MaterialIcon::Security => {
            let pts = vec![
                pt(0.50, 0.10),
                pt(0.84, 0.24),
                pt(0.82, 0.56),
                pt(0.66, 0.79),
                pt(0.50, 0.90),
                pt(0.34, 0.79),
                pt(0.18, 0.56),
                pt(0.16, 0.24),
            ];
            painter.add(egui::Shape::convex_polygon(
                pts,
                Color32::from_rgba_unmultiplied(color.r(), color.g(), color.b(), 28),
                stroke,
            ));
            painter.circle_filled(pt(0.50, 0.46), s * 0.09, color);
            painter.line_segment([pt(0.50, 0.48), pt(0.50, 0.68)], stroke);
        }
        MaterialIcon::Timer => {
            painter.circle_stroke(pt(0.50, 0.55), s * 0.31, stroke);
            painter.line_segment([pt(0.40, 0.14), pt(0.60, 0.14)], stroke);
            painter.line_segment([pt(0.50, 0.55), pt(0.50, 0.36)], stroke);
            painter.line_segment([pt(0.50, 0.55), pt(0.64, 0.60)], stroke);
        }
        MaterialIcon::CheckCircle => {
            painter.circle_stroke(c, s * 0.38, stroke);
            painter.line_segment([pt(0.31, 0.51), pt(0.44, 0.64)], stroke);
            painter.line_segment([pt(0.44, 0.64), pt(0.69, 0.37)], stroke);
        }
        MaterialIcon::Warning => {
            let tri = vec![pt(0.50, 0.14), pt(0.88, 0.84), pt(0.12, 0.84)];
            painter.add(egui::Shape::convex_polygon(
                tri,
                Color32::from_rgba_unmultiplied(color.r(), color.g(), color.b(), 32),
                stroke,
            ));
            painter.line_segment([pt(0.50, 0.40), pt(0.50, 0.62)], stroke);
            painter.circle_filled(pt(0.50, 0.73), s * 0.055, color);
        }
        MaterialIcon::Password => {
            for &x in &[0.22, 0.50, 0.78] {
                painter.circle_filled(pt(x, 0.46), s * 0.09, color);
            }
            painter.line_segment([pt(0.14, 0.74), pt(0.86, 0.74)], stroke);
        }
        MaterialIcon::ChevronDown => {
            painter.line_segment([pt(0.24, 0.38), pt(0.50, 0.64)], stroke);
            painter.line_segment([pt(0.50, 0.64), pt(0.76, 0.38)], stroke);
        }
        MaterialIcon::ChevronUp => {
            painter.line_segment([pt(0.24, 0.62), pt(0.50, 0.36)], stroke);
            painter.line_segment([pt(0.50, 0.36), pt(0.76, 0.62)], stroke);
        }
        MaterialIcon::Visibility => {
            painter.circle_stroke(c, s * 0.14, stroke);
            let pts_top = vec![pt(0.12, 0.50), pt(0.32, 0.30), pt(0.50, 0.25), pt(0.68, 0.30), pt(0.88, 0.50)];
            let pts_bot = vec![pt(0.12, 0.50), pt(0.32, 0.70), pt(0.50, 0.75), pt(0.68, 0.70), pt(0.88, 0.50)];
            painter.add(egui::Shape::line(pts_top, thin));
            painter.add(egui::Shape::line(pts_bot, thin));
        }
    }
}

fn draw_cloud_outline(painter: &Painter, rect: Rect, stroke: Stroke) {
    let pt = |nx: f32, ny: f32| Pos2::new(rect.left() + nx * rect.width(), rect.top() + ny * rect.height());
    let pts = vec![
        pt(0.26, 0.76),
        pt(0.76, 0.76),
        pt(0.87, 0.67),
        pt(0.87, 0.53),
        pt(0.76, 0.44),
        pt(0.68, 0.28),
        pt(0.50, 0.22),
        pt(0.34, 0.30),
        pt(0.27, 0.44),
        pt(0.14, 0.52),
        pt(0.14, 0.67),
    ];
    painter.add(egui::Shape::closed_line(pts, stroke));
}
