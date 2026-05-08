import SwiftUI

/// Semantic decision palette layered on top of the system theme — used for the decision pill
/// and BEST badge so the meaning is unambiguous in both color schemes.
struct DecisionPalette {
    let acceptBg: Color
    let onAccept: Color
    let maybeBg: Color
    let onMaybe: Color
    let rejectBg: Color
    let onReject: Color
    let reviewBg: Color
    let onReview: Color
    let bestAccent: Color
}

enum DecisionColors {
    static let light = DecisionPalette(
        acceptBg: Color(red: 0.81, green: 0.96, blue: 0.85),
        onAccept: Color(red: 0.02, green: 0.24, blue: 0.12),
        maybeBg: Color(red: 1.00, green: 0.95, blue: 0.78),
        onMaybe: Color(red: 0.43, green: 0.23, blue: 0.00),
        rejectBg: Color(red: 1.00, green: 0.89, blue: 0.89),
        onReject: Color(red: 0.48, green: 0.07, blue: 0.04),
        reviewBg: Color(red: 0.90, green: 0.91, blue: 0.92),
        onReview: Color(red: 0.22, green: 0.25, blue: 0.32),
        bestAccent: Color(red: 0.04, green: 0.42, blue: 0.23)
    )
    static let dark = DecisionPalette(
        acceptBg: Color(red: 0.05, green: 0.32, blue: 0.19),
        onAccept: Color(red: 0.71, green: 0.94, blue: 0.79),
        maybeBg: Color(red: 0.42, green: 0.23, blue: 0.00),
        onMaybe: Color(red: 1.00, green: 0.84, blue: 0.57),
        rejectBg: Color(red: 0.48, green: 0.07, blue: 0.04),
        onReject: Color(red: 1.00, green: 0.78, blue: 0.76),
        reviewBg: Color(red: 0.16, green: 0.19, blue: 0.26),
        onReview: Color(red: 0.82, green: 0.84, blue: 0.86),
        bestAccent: Color(red: 0.49, green: 0.85, blue: 0.63)
    )
}

private struct DecisionPaletteKey: EnvironmentKey {
    static let defaultValue = DecisionColors.light
}

extension EnvironmentValues {
    var decisionPalette: DecisionPalette {
        get { self[DecisionPaletteKey.self] }
        set { self[DecisionPaletteKey.self] = newValue }
    }
}

/// Wrap a view to make the right palette available based on color scheme.
struct DecisionPaletteHost<Content: View>: View {
    @Environment(\.colorScheme) private var scheme
    let content: () -> Content
    init(@ViewBuilder _ content: @escaping () -> Content) { self.content = content }
    var body: some View {
        content()
            .environment(\.decisionPalette, scheme == .dark ? DecisionColors.dark : DecisionColors.light)
    }
}
