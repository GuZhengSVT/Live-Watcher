//! Crisp geometric vector icons painted directly with egui::Painter,
//! avoiding missing glyph/tofu issues across Linux desktop fonts.

use std::f32::consts::PI;

use egui::{pos2, vec2, Color32, CornerRadius, Pos2, Rect, Response, Sense, Stroke, Ui};

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Icon {
    RadioWaves,
    People,
    Calendar,
    CalendarAdd,
    Bell,
    BellSlash,
    Refresh,
    Plus,
    Search,
    Sidebar,
    Settings,
    WidgetGrid,
    Person,
    Ellipsis,
    Warning,
    CloseCircle,
    ChevronLeft,
    ChevronRight,
    ChevronDown,
    Play,
    PlayRect,
    PlayTv,
    Bubble,
    Filter,
    FilterFilled,
    List,
    Paintbrush,
    UpDown,
    CheckCircle,
    PersonAdd,
}

pub fn icon_button(ui: &mut Ui, icon: Icon, size: f32, color: Color32, tooltip: &str) -> Response {
    let box_size = (size + 12.0).max(26.0);
    let (rect, response) = ui.allocate_exact_size(vec2(box_size, box_size), Sense::click());
    if response.hovered() {
        ui.painter()
            .rect_filled(rect, 7.0, ui.visuals().widgets.hovered.bg_fill);
    }
    let icon_rect = Rect::from_center_size(rect.center(), vec2(size, size));
    paint_icon(ui.painter(), icon_rect, icon, color);
    response
        .on_hover_cursor(egui::CursorIcon::PointingHand)
        .on_hover_text(tooltip)
}

pub fn paint_icon(painter: &egui::Painter, rect: Rect, icon: Icon, color: Color32) {
    let c = rect.center();
    let s = rect.width().min(rect.height());
    let w = (s * 0.105).clamp(1.25, 2.4);
    let stroke = Stroke::new(w, color);

    match icon {
        Icon::RadioWaves => {
            painter.circle_filled(c, s * 0.11, color);
            for (r_frac, start_deg) in [(0.26, -42.0_f32), (0.43, -48.0_f32)] {
                let r = s * r_frac;
                for side in [0.0_f32, PI] {
                    arc(
                        painter,
                        c,
                        r,
                        side + start_deg.to_radians(),
                        side - start_deg.to_radians(),
                        stroke,
                    );
                }
            }
        }
        Icon::People => {
            // Front person
            let head_l = pos2(c.x - s * 0.13, c.y - s * 0.16);
            painter.circle_stroke(head_l, s * 0.13, stroke);
            arc(
                painter,
                pos2(c.x - s * 0.13, c.y + s * 0.34),
                s * 0.28,
                PI * 1.15,
                PI * 1.85,
                stroke,
            );
            // Secondary person
            let head_r = pos2(c.x + s * 0.21, c.y - s * 0.12);
            painter.circle_stroke(head_r, s * 0.10, stroke);
            arc(
                painter,
                pos2(c.x + s * 0.21, c.y + s * 0.32),
                s * 0.22,
                PI * 1.25,
                PI * 1.82,
                stroke,
            );
        }
        Icon::Calendar | Icon::CalendarAdd => {
            let box_rect = Rect::from_center_size(c + vec2(0.0, s * 0.04), vec2(s * 0.74, s * 0.66));
            painter.rect_stroke(box_rect, 2.5, stroke, egui::StrokeKind::Middle);
            let bar_y = box_rect.top() + box_rect.height() * 0.32;
            painter.line_segment(
                [pos2(box_rect.left(), bar_y), pos2(box_rect.right(), bar_y)],
                stroke,
            );
            for dx in [-0.18_f32, 0.18] {
                let x = c.x + s * dx;
                painter.line_segment(
                    [
                        pos2(x, box_rect.top() - s * 0.10),
                        pos2(x, box_rect.top() + s * 0.06),
                    ],
                    stroke,
                );
            }
            if icon == Icon::CalendarAdd {
                let pc = pos2(c.x, (bar_y + box_rect.bottom()) * 0.52);
                let arm = s * 0.11;
                painter.line_segment([pos2(pc.x - arm, pc.y), pos2(pc.x + arm, pc.y)], stroke);
                painter.line_segment([pos2(pc.x, pc.y - arm), pos2(pc.x, pc.y + arm)], stroke);
            }
        }
        Icon::Bell | Icon::BellSlash => {
            let top = c.y - s * 0.34;
            let bot = c.y + s * 0.18;
            let bell = [
                pos2(c.x - s * 0.28, bot),
                pos2(c.x - s * 0.21, top + s * 0.14),
                pos2(c.x, top),
                pos2(c.x + s * 0.21, top + s * 0.14),
                pos2(c.x + s * 0.28, bot),
            ];
            for pair in bell.windows(2) {
                painter.line_segment([pair[0], pair[1]], stroke);
            }
            painter.line_segment(
                [pos2(c.x - s * 0.34, bot), pos2(c.x + s * 0.34, bot)],
                stroke,
            );
            painter.circle_filled(pos2(c.x, bot + s * 0.12), s * 0.065, color);
            if icon == Icon::BellSlash {
                painter.line_segment(
                    [
                        pos2(c.x - s * 0.35, c.y - s * 0.33),
                        pos2(c.x + s * 0.35, c.y + s * 0.33),
                    ],
                    Stroke::new(w * 1.15, color),
                );
            }
        }
        Icon::Refresh => {
            let r = s * 0.34;
            let start = 0.08 * PI;
            let end = 1.72 * PI;
            arc(painter, c, r, start, end, stroke);
            let tip = pos2(c.x + r * end.cos(), c.y + r * end.sin());
            let back = end + PI * 1.5;
            let head = s * 0.24;
            let a1 = back - 0.68;
            let a2 = back + 0.68;
            painter.line_segment([tip, tip + vec2(head * a1.cos(), head * a1.sin())], stroke);
            painter.line_segment([tip, tip + vec2(head * a2.cos(), head * a2.sin())], stroke);
        }
        Icon::Plus => {
            let arm = s * 0.32;
            painter.line_segment([pos2(c.x - arm, c.y), pos2(c.x + arm, c.y)], stroke);
            painter.line_segment([pos2(c.x, c.y - arm), pos2(c.x, c.y + arm)], stroke);
        }
        Icon::Search => {
            let center = pos2(c.x - s * 0.07, c.y - s * 0.07);
            let r = s * 0.26;
            painter.circle_stroke(center, r, stroke);
            let start = center + vec2(r * 0.72, r * 0.72);
            let end = pos2(c.x + s * 0.35, c.y + s * 0.35);
            painter.line_segment([start, end], stroke);
        }
        Icon::Sidebar => {
            let box_rect = Rect::from_center_size(c, vec2(s * 0.78, s * 0.62));
            painter.rect_stroke(box_rect, 2.5, stroke, egui::StrokeKind::Middle);
            let split_x = box_rect.left() + box_rect.width() * 0.33;
            painter.line_segment(
                [pos2(split_x, box_rect.top()), pos2(split_x, box_rect.bottom())],
                stroke,
            );
            for frac in [0.32_f32, 0.52, 0.72] {
                let y = box_rect.top() + box_rect.height() * frac;
                painter.line_segment(
                    [
                        pos2(box_rect.left() + box_rect.width() * 0.10, y),
                        pos2(split_x - box_rect.width() * 0.09, y),
                    ],
                    stroke,
                );
            }
        }
        Icon::Settings => {
            painter.circle_stroke(c, s * 0.15, stroke);
            painter.circle_stroke(c, s * 0.31, Stroke::new(w * 0.9, color));
            for i in 0..8 {
                let a = PI * 0.25 * i as f32;
                let p0 = pos2(c.x + s * 0.30 * a.cos(), c.y + s * 0.30 * a.sin());
                let p1 = pos2(c.x + s * 0.42 * a.cos(), c.y + s * 0.42 * a.sin());
                painter.line_segment([p0, p1], stroke);
            }
        }
        Icon::WidgetGrid => {
            let gap = s * 0.09;
            let left_w = s * 0.35;
            let right_w = s * 0.35;
            let total_w = left_w + gap + right_w;
            let x0 = c.x - total_w * 0.5;
            let x1 = x0 + left_w + gap;
            let total_h = s * 0.66;
            let y0 = c.y - total_h * 0.5;
            let small_h = (total_h - gap) * 0.5;
            painter.rect_stroke(
                Rect::from_min_size(pos2(x0, y0), vec2(left_w, small_h)),
                2.0,
                stroke,
                egui::StrokeKind::Middle,
            );
            painter.rect_stroke(
                Rect::from_min_size(pos2(x0, y0 + small_h + gap), vec2(left_w, small_h)),
                2.0,
                stroke,
                egui::StrokeKind::Middle,
            );
            painter.rect_stroke(
                Rect::from_min_size(pos2(x1, y0), vec2(right_w, total_h)),
                2.0,
                stroke,
                egui::StrokeKind::Middle,
            );
        }
        Icon::Person => {
            painter.circle_filled(pos2(c.x, c.y - s * 0.16), s * 0.17, color);
            let shoulders = Rect::from_center_size(
                pos2(c.x, c.y + s * 0.22),
                vec2(s * 0.62, s * 0.34),
            );
            painter.rect_filled(shoulders, CornerRadius::same((s * 0.17) as u8), color);
        }
        Icon::PersonAdd => {
            let head = pos2(c.x - s * 0.09, c.y - s * 0.16);
            painter.circle_stroke(head, s * 0.16, stroke);
            arc(
                painter,
                pos2(c.x - s * 0.09, c.y + s * 0.38),
                s * 0.32,
                PI * 1.15,
                PI * 1.85,
                stroke,
            );
            let pc = pos2(c.x + s * 0.28, c.y - s * 0.06);
            let arm = s * 0.12;
            painter.line_segment([pos2(pc.x - arm, pc.y), pos2(pc.x + arm, pc.y)], stroke);
            painter.line_segment([pos2(pc.x, pc.y - arm), pos2(pc.x, pc.y + arm)], stroke);
        }
        Icon::Ellipsis => {
            let r = (s * 0.08).max(1.2);
            for dx in [-0.26_f32, 0.0, 0.26] {
                painter.circle_filled(pos2(c.x + s * dx, c.y), r, color);
            }
        }
        Icon::Warning => {
            let top = pos2(c.x, c.y - s * 0.34);
            let bl = pos2(c.x - s * 0.38, c.y + s * 0.32);
            let br = pos2(c.x + s * 0.38, c.y + s * 0.32);
            painter.add(egui::Shape::convex_polygon(
                vec![top, br, bl],
                color,
                Stroke::NONE,
            ));
            let mark = Color32::WHITE;
            painter.line_segment(
                [pos2(c.x, c.y - s * 0.10), pos2(c.x, c.y + s * 0.10)],
                Stroke::new((w * 1.1).max(1.6), mark),
            );
            painter.circle_filled(pos2(c.x, c.y + s * 0.21), (s * 0.055).max(1.0), mark);
        }
        Icon::CloseCircle => {
            painter.circle_filled(c, s * 0.38, color);
            let arm = s * 0.16;
            let mark = Stroke::new(w, Color32::WHITE);
            painter.line_segment(
                [pos2(c.x - arm, c.y - arm), pos2(c.x + arm, c.y + arm)],
                mark,
            );
            painter.line_segment(
                [pos2(c.x + arm, c.y - arm), pos2(c.x - arm, c.y + arm)],
                mark,
            );
        }
        Icon::ChevronLeft => {
            let dx = s * 0.14;
            let dy = s * 0.26;
            painter.line_segment([pos2(c.x + dx, c.y - dy), pos2(c.x - dx, c.y)], stroke);
            painter.line_segment([pos2(c.x - dx, c.y), pos2(c.x + dx, c.y + dy)], stroke);
        }
        Icon::ChevronRight => {
            let dx = s * 0.14;
            let dy = s * 0.26;
            painter.line_segment([pos2(c.x - dx, c.y - dy), pos2(c.x + dx, c.y)], stroke);
            painter.line_segment([pos2(c.x + dx, c.y), pos2(c.x - dx, c.y + dy)], stroke);
        }
        Icon::ChevronDown => {
            let dx = s * 0.26;
            let dy = s * 0.14;
            painter.line_segment([pos2(c.x - dx, c.y - dy), pos2(c.x, c.y + dy)], stroke);
            painter.line_segment([pos2(c.x, c.y + dy), pos2(c.x + dx, c.y - dy)], stroke);
        }
        Icon::Play => {
            let pts = vec![
                pos2(c.x - s * 0.20, c.y - s * 0.28),
                pos2(c.x + s * 0.30, c.y),
                pos2(c.x - s * 0.20, c.y + s * 0.28),
            ];
            painter.add(egui::Shape::convex_polygon(pts, color, Stroke::NONE));
        }
        Icon::PlayRect => {
            let box_rect = Rect::from_center_size(c, vec2(s * 0.78, s * 0.58));
            painter.rect_stroke(box_rect, 2.5, stroke, egui::StrokeKind::Middle);
            let pts = vec![
                pos2(c.x - s * 0.10, c.y - s * 0.15),
                pos2(c.x + s * 0.16, c.y),
                pos2(c.x - s * 0.10, c.y + s * 0.15),
            ];
            painter.add(egui::Shape::convex_polygon(pts, color, Stroke::NONE));
        }
        Icon::PlayTv => {
            let box_rect = Rect::from_center_size(c - vec2(0.0, s * 0.05), vec2(s * 0.80, s * 0.56));
            painter.rect_stroke(box_rect, 3.0, stroke, egui::StrokeKind::Middle);
            let base_y = box_rect.bottom() + s * 0.12;
            painter.line_segment([pos2(c.x - s * 0.22, base_y), pos2(c.x + s * 0.22, base_y)], stroke);
            let pts = vec![
                pos2(box_rect.center().x - s * 0.09, box_rect.center().y - s * 0.13),
                pos2(box_rect.center().x + s * 0.15, box_rect.center().y),
                pos2(box_rect.center().x - s * 0.09, box_rect.center().y + s * 0.13),
            ];
            painter.add(egui::Shape::convex_polygon(pts, color, Stroke::NONE));
        }
        Icon::Bubble => {
            let box_rect = Rect::from_center_size(c - vec2(0.0, s * 0.04), vec2(s * 0.74, s * 0.54));
            painter.rect_stroke(box_rect, 3.0, stroke, egui::StrokeKind::Middle);
            painter.line_segment(
                [
                    pos2(box_rect.left() + s * 0.14, box_rect.center().y - s * 0.07),
                    pos2(box_rect.right() - s * 0.14, box_rect.center().y - s * 0.07),
                ],
                stroke,
            );
            painter.line_segment(
                [
                    pos2(box_rect.left() + s * 0.14, box_rect.center().y + s * 0.09),
                    pos2(box_rect.center().x + s * 0.08, box_rect.center().y + s * 0.09),
                ],
                stroke,
            );
        }
        Icon::Filter | Icon::FilterFilled => {
            if icon == Icon::FilterFilled {
                painter.circle_filled(c, s * 0.40, color);
                let mark = Stroke::new(w, Color32::WHITE);
                for (dy, half_w) in [(-0.13_f32, 0.21_f32), (0.0, 0.14), (0.13, 0.07)] {
                    let y = c.y + s * dy;
                    painter.line_segment([pos2(c.x - s * half_w, y), pos2(c.x + s * half_w, y)], mark);
                }
            } else {
                painter.circle_stroke(c, s * 0.36, stroke);
                for (dy, half_w) in [(-0.12_f32, 0.19_f32), (0.0, 0.12), (0.12, 0.06)] {
                    let y = c.y + s * dy;
                    painter.line_segment([pos2(c.x - s * half_w, y), pos2(c.x + s * half_w, y)], stroke);
                }
            }
        }
        Icon::List => {
            for dy in [-0.20_f32, 0.0, 0.20] {
                let y = c.y + s * dy;
                painter.circle_filled(pos2(c.x - s * 0.27, y), (s * 0.05).max(1.0), color);
                painter.line_segment([pos2(c.x - s * 0.12, y), pos2(c.x + s * 0.32, y)], stroke);
            }
        }
        Icon::Paintbrush => {
            painter.line_segment(
                [
                    pos2(c.x - s * 0.26, c.y + s * 0.26),
                    pos2(c.x + s * 0.26, c.y - s * 0.26),
                ],
                Stroke::new(w * 1.4, color),
            );
            painter.circle_filled(pos2(c.x - s * 0.24, c.y + s * 0.24), s * 0.11, color);
        }
        Icon::UpDown => {
            painter.circle_stroke(c, s * 0.37, stroke);
            let lx = c.x - s * 0.11;
            let rx = c.x + s * 0.11;
            painter.line_segment([pos2(lx, c.y - s * 0.16), pos2(lx, c.y + s * 0.16)], stroke);
            painter.line_segment([pos2(rx, c.y - s * 0.16), pos2(rx, c.y + s * 0.16)], stroke);
            painter.line_segment([pos2(lx, c.y - s * 0.18), pos2(lx - s * 0.08, c.y - s * 0.08)], stroke);
            painter.line_segment([pos2(lx, c.y - s * 0.18), pos2(lx + s * 0.08, c.y - s * 0.08)], stroke);
            painter.line_segment([pos2(rx, c.y + s * 0.18), pos2(rx - s * 0.08, c.y + s * 0.08)], stroke);
            painter.line_segment([pos2(rx, c.y + s * 0.18), pos2(rx + s * 0.08, c.y + s * 0.08)], stroke);
        }
        Icon::CheckCircle => {
            painter.circle_filled(c, s * 0.38, color);
            let mark = Stroke::new(w * 1.1, Color32::WHITE);
            let p1 = pos2(c.x - s * 0.16, c.y);
            let p2 = pos2(c.x - s * 0.03, c.y + s * 0.14);
            let p3 = pos2(c.x + s * 0.20, c.y - s * 0.13);
            painter.line_segment([p1, p2], mark);
            painter.line_segment([p2, p3], mark);
        }
    }
}

fn arc(painter: &egui::Painter, center: Pos2, radius: f32, start: f32, end: f32, stroke: Stroke) {
    const STEPS: usize = 24;
    let pts: Vec<Pos2> = (0..=STEPS)
        .map(|i| {
            let t = i as f32 / STEPS as f32;
            let a = start + (end - start) * t;
            pos2(center.x + radius * a.cos(), center.y + radius * a.sin())
        })
        .collect();
    painter.add(egui::Shape::line(pts, stroke));
}
