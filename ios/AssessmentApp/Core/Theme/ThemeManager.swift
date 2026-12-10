import SwiftUI
import Combine

enum AppColorScheme: String, CaseIterable, Identifiable {
    case system = "Системная"
    case light = "Светлая"
    case dark = "Тёмная"
    
    var id: String { rawValue }
    
    var colorScheme: ColorScheme? {
        switch self {
        case .system: return nil
        case .light: return .light
        case .dark: return .dark
        }
    }
}

final class ThemeManager: ObservableObject {
    @AppStorage("selectedColorScheme") var selectedSchemeRaw: String = AppColorScheme.system.rawValue {
        didSet { objectWillChange.send() }
    }
    
    var selectedScheme: AppColorScheme {
        get { AppColorScheme(rawValue: selectedSchemeRaw) ?? .system }
        set { selectedSchemeRaw = newValue.rawValue }
    }
    
    var currentBrand: OrganizationBrand {
        OrganizationBrand.current
    }
    
    var brandTitle: String {
        currentBrand.rawValue
    }
    
    // MARK: - Точные цвета с сайтов ulstu.ru и ritg.ru
    
    /// Главный фирменный цвет
    var accentColor: Color {
        switch currentBrand {
        case .vtDepartment:
            // Фирменный глубокий синий УлГТУ (#0B5694)
            return Color(red: 0.043, green: 0.337, blue: 0.580)
        case .ritg:
            // Фирменный небесно-голубой РИТГ (#1495E0)
            return Color(red: 0.078, green: 0.584, blue: 0.878)
        }
    }
    
    /// Тёмный фирменный оттенок (для шапки баннера в стиле ritg.ru #182936 / УлГТУ #073B66)
    var darkBrandSurface: Color {
        switch currentBrand {
        case .vtDepartment:
            return Color(red: 0.027, green: 0.231, blue: 0.400)
        case .ritg:
            return Color(red: 0.094, green: 0.161, blue: 0.212)
        }
    }
    
    /// Светлая подложка под иконки (как в карточках услуг и вакансий на ritg.ru #E6F4FC)
    var softAccentTint: Color {
        accentColor.opacity(0.12)
    }
    
    // MARK: - Фоны и карточки
    
    var backgroundColor: Color {
        switch currentBrand {
        case .vtDepartment:
            // Чистый белый/светлый фон как на ulstu.ru
            return Color(.systemBackground)
        case .ritg:
            // Мягкий ледяной серо-голубой фон как на ritg.ru
            return Color(.systemGroupedBackground)
        }
    }
    
    var cardBackgroundColor: Color {
        switch currentBrand {
        case .vtDepartment:
            return Color(.secondarySystemBackground)
        case .ritg:
            return Color(.secondarySystemGroupedBackground)
        }
    }
    
    /// Обводка карточек (на ulstu.ru — заметный синий контур, на ritg.ru — тонкая холодная рамка)
    var subtleBorderColor: Color {
        switch currentBrand {
        case .vtDepartment:
            return accentColor.opacity(0.35)
        case .ritg:
            return Color.primary.opacity(0.08)
        }
    }
    
    var borderWidth: CGFloat {
        currentBrand == .vtDepartment ? 1.2 : 1.0
    }
    
    // MARK: - Геометрия интерфейса
    
    var cardCornerRadius: CGFloat {
        switch currentBrand {
        case .vtDepartment:
            return 10 // Строгие прямоугольные карточки как на ulstu.ru
        case .ritg:
            return 20 // Плавные современные карточки как на ritg.ru
        }
    }
    
    var buttonCornerRadius: CGFloat {
        switch currentBrand {
        case .vtDepartment:
            return 8  // Прямоугольная кнопка как «Войти» в личном кабинете УлГТУ
        case .ritg:
            return 999 // Полная капсула как кнопки на ritg.ru
        }
    }
}

// MARK: - Фирменные модификаторы и компоненты

struct BrandCardModifier: ViewModifier {
    @EnvironmentObject var themeManager: ThemeManager
    
    func body(content: Content) -> some View {
        content
            .background(themeManager.cardBackgroundColor)
            .clipShape(RoundedRectangle(cornerRadius: themeManager.cardCornerRadius))
            .overlay(
                RoundedRectangle(cornerRadius: themeManager.cardCornerRadius)
                    .stroke(themeManager.subtleBorderColor, lineWidth: themeManager.borderWidth)
            )
            .shadow(
                color: themeManager.currentBrand == .ritg ? Color.black.opacity(0.04) : Color.clear,
                radius: 10, x: 0, y: 4
            )
    }
}

struct BrandPrimaryButtonStyle: ButtonStyle {
    @EnvironmentObject var themeManager: ThemeManager
    var isDisabled: Bool = false
    
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .foregroundStyle(.white)
            .background(isDisabled ? Color.gray.opacity(0.4) : themeManager.accentColor)
            .clipShape(RoundedRectangle(cornerRadius: themeManager.buttonCornerRadius))
            .scaleEffect(configuration.isPressed ? 0.98 : 1.0)
            .animation(.easeOut(duration: 0.15), value: configuration.isPressed)
    }
}

/// Фирменный надзаголовок с горизонтальной чертой как на сайте ritg.ru («— УСЛУГИ»)
struct BrandSectionEyebrow: View {
    @EnvironmentObject var themeManager: ThemeManager
    let text: String
    
    var body: some View {
        if themeManager.currentBrand == .ritg {
            HStack(spacing: 8) {
                Rectangle()
                    .fill(themeManager.accentColor)
                    .frame(width: 18, height: 2)
                Text(text.uppercased())
                    .font(.caption2.bold())
                    .tracking(1.0)
                    .foregroundStyle(themeManager.accentColor)
            }
        }
    }
}

extension View {
    func brandCardStyle() -> some View {
        modifier(BrandCardModifier())
    }
}
