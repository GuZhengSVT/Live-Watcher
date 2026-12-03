import AppKit
import SwiftUI

private struct WatcherAppearanceKey: EnvironmentKey {
    static let defaultValue = Appearance()
}

extension EnvironmentValues {
    var watcherAppearance: Appearance {
        get { self[WatcherAppearanceKey.self] }
        set { self[WatcherAppearanceKey.self] = newValue }
    }
}

/// Text and controls use the system's semantic colors. A palette only supplies the accent
/// and a faint canvas tint behind content, in the spirit of the reading themes in Apple Books.
struct AppTheme {
    let accent: Color
    let canvas: Color
    /// Grouped boxes on the canvas, like the sections of a grouped form.
    let raised: Color
    /// Hairline around raised content.
    let hairline: Color
    /// Shown in the palette picker.
    let swatch: Color

    init(palette: AppearancePalette, scheme: ColorScheme) {
        let dark = scheme == .dark
        raised = dark ? Color.white.opacity(0.07) : Color.white
        hairline = Color.primary.opacity(dark ? 0.12 : 0.08)
        switch palette {
        case .mint:
            accent = Self.color(dark ? 0x6CC495 : 0x2E7D57)
            canvas = Self.color(dark ? 0x1C211E : 0xF3F7F1)
            swatch = Self.color(0x4FA176)
        case .white:
            accent = .accentColor
            canvas = Color(nsColor: .textBackgroundColor)
            swatch = .white
        case .black:
            // Graphite in dark mode keeps white labels on prominent controls legible.
            accent = Self.color(dark ? 0x8E8E93 : 0x1D1D1F)
            canvas = Self.color(dark ? 0x000000 : 0xF5F5F7)
            swatch = Self.color(0x1D1D1F)
        case .claude:
            accent = Self.color(dark ? 0xE38B68 : 0xBF5A36)
            canvas = Self.color(dark ? 0x23201D : 0xF8F5EF)
            swatch = Self.color(0xD97757)
        case .winter:
            accent = Self.color(dark ? 0x7DB0E6 : 0x2E6CAD)
            canvas = Self.color(dark ? 0x1B1F26 : 0xF2F6FB)
            swatch = Self.color(0x4A86C5)
        }
    }

    /// Color used for live indicators, matching the "LIVE" badge in Apple TV.
    static let live = Color(nsColor: .systemRed)

    static func color(_ hex: UInt32) -> Color {
        Color(red: Double((hex >> 16) & 255) / 255,
              green: Double((hex >> 8) & 255) / 255,
              blue: Double(hex & 255) / 255)
    }
}

extension AppearancePalette {
    var title: String {
        switch self {
        case .mint: "奶绿"
        case .white: "纯白"
        case .black: "纯黑"
        case .claude: "Claude"
        case .winter: "冬季"
        }
    }
}

/// Text styles that follow the user's base font size. Offsets mirror the macOS type ramp around a 13 pt body.
enum ScaledStyle {
    case largeTitle, title, title2, title3, headline, body, callout, subheadline, footnote

    func size(base: Double) -> CGFloat {
        let offset: Double = switch self {
        case .largeTitle: 13
        case .title: 8
        case .title2: 4
        case .title3: 2
        case .headline, .body: 0
        case .callout: -1
        case .subheadline: -2
        case .footnote: -3
        }
        return CGFloat(max(9, base + offset))
    }

    var weight: Font.Weight {
        switch self {
        case .largeTitle, .title, .title2: .bold
        case .headline: .semibold
        default: .regular
        }
    }
}

private struct ScaledFont: ViewModifier {
    @Environment(\.watcherAppearance) private var appearance
    let style: ScaledStyle
    let weight: Font.Weight?
    let design: Font.Design

    func body(content: Content) -> some View {
        content.font(.system(size: style.size(base: appearance.fontSize), weight: weight ?? style.weight, design: design))
    }
}

extension View {
    func scaledFont(_ style: ScaledStyle, weight: Font.Weight? = nil, design: Font.Design = .default) -> some View {
        modifier(ScaledFont(style: style, weight: weight, design: design))
    }
}
