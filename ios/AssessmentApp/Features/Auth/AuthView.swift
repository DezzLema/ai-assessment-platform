import SwiftUI
import UIKit

// Экран входа и регистрации.
struct AuthView: View {
    @EnvironmentObject var themeManager: ThemeManager
    @ObservedObject var authViewModel: AuthViewModel
    
    @State private var isRegisterMode = false
    @State private var fullName = ""
    @State private var email = ""
    @State private var password = ""
    @State private var directions: [Direction] = []
    @State private var selectedDirectionId: UUID?
    @State private var directionLoadError: String?
    @State private var showLoginHint = false
    @State private var consent = false

    @FocusState private var focusedField: AuthField?

    private enum AuthField: Hashable {
        case email
        case password
    }

    // Для ВТ согласие на ПДн обязательно, для РИТГ нет.
    private var consentRequired: Bool {
        themeManager.currentBrand == .vtDepartment
    }

    // Можно ли отправить регистрацию.
    private var canSubmitRegistration: Bool {
        !fullName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty &&
        !email.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty &&
        password.count >= 8 &&
        (!consentRequired || consent) &&
        selectedDirectionId != nil
    }

    // Нормализация ввода.

    // Оставляет только ASCII: при русской раскладке в поля попадает кириллица.
    private func asciiOnly(_ value: String) -> String {
        String(value.unicodeScalars.filter(\.isASCII).map(Character.init))
    }

    // Email дополнительно чистится от пробелов и переводов строк.
    private func sanitizedEmail(_ value: String) -> String {
        asciiOnly(value).filter { !" \n\r\t\u{00A0}".contains($0) }
    }

    // Отправляет вход или первый шаг регистрации.
    private func submitCredentials() {
        guard !authViewModel.isLoading else { return }
        if isRegisterMode && !canSubmitRegistration { return }
        Task {
            if isRegisterMode {
                await authViewModel.register(
                    fullName: fullName,
                    email: email,
                    password: password,
                    directionId: selectedDirectionId,
                    consent: consent,
                    consentRequired: consentRequired
                )
            } else {
                await authViewModel.login(email: email, password: password)
            }
        }
    }

    // Форма в зависимости от бренда, загрузка направлений при старте.
    var body: some View {
        NavigationStack {
            ScrollView {
                if themeManager.currentBrand == .vtDepartment {
                    ulstuAuthContent
                } else {
                    ritgAuthContent
                }
            }
            .background(themeManager.backgroundColor)
            .task {
                await loadDirections()
            }
            .sheet(isPresented: $authViewModel.isAwaitingVerification) {
                VerificationCodeSheet(authViewModel: authViewModel)
                    .presentationDetents([.medium])
            }
        }
    }
    
    // Загружает справочник направлений с сервера.
    private func loadDirections() async {
        // id направлений — UUID с сервера, их сразу можно отправлять в direction_id.
        let loaded = await authViewModel.fetchDirections()
        directions = loaded
        if loaded.isEmpty {
            directionLoadError = "Не удалось загрузить список направлений. Проверьте подключение к серверу."
        } else {
            directionLoadError = nil
            if selectedDirectionId == nil || !loaded.contains(where: { $0.id == selectedDirectionId }) {
                selectedDirectionId = loaded.first?.id
            }
        }
    }
    
    // Строка согласия на обработку ПДн.
    private var consentRow: some View {
        Button {
            consent.toggle()
        } label: {
            HStack(alignment: .top, spacing: 10) {
                Image(systemName: consent ? "checkmark.square.fill" : "square")
                    .font(.title3)
                    .foregroundStyle(consent ? themeManager.accentColor : .secondary)
                Text("Согласен на обработку персональных данных и принимаю политику конфиденциальности")
                    .font(.system(size: 12))
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.leading)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Согласие на обработку персональных данных")
        .accessibilityValue(consent ? "Да" : "Нет")
    }

    // Экран входа в стиле УлГТУ.
    private var ulstuAuthContent: some View {
        VStack(spacing: 18) {
            VStack(spacing: 10) {
                UlstuEmblemView(color: themeManager.accentColor)
                    .frame(width: 150, height: 76)
                
                Text("Ульяновский государственный\nтехнический университет")
                    .font(.subheadline.bold())
                    .foregroundStyle(themeManager.accentColor)
                    .multilineTextAlignment(.center)
            }
            .padding(.top, 24)
            
            VStack(spacing: 4) {
                Text(isRegisterMode ? "Регистрация" : "Вход")
                    .font(.system(size: 30, weight: .medium))
                    .foregroundStyle(.primary)
                
                Text("Личный кабинет • Кафедра ВТ")
                    .font(.title3.weight(.regular))
                    .foregroundStyle(.primary.opacity(0.85))
            }
            .padding(.top, 4)
            
            VStack(spacing: 12) {
                if isRegisterMode {
                    TextField("ФИО (Иванов Иван Иванович)", text: $fullName)
                        .textContentType(.name)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 13)
                        .background(Color(.systemBackground))
                        .overlay(
                            RoundedRectangle(cornerRadius: 4)
                                .stroke(Color(.systemGray3), lineWidth: 1)
                        )
                    
                    Picker("Направление", selection: $selectedDirectionId) {
                        ForEach(directions) { dir in
                            Text(dir.title).tag(Optional(dir.id))
                        }
                    }
                    .pickerStyle(.menu)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 8)
                    .background(Color(.systemBackground))
                    .overlay(
                        RoundedRectangle(cornerRadius: 4)
                            .stroke(Color(.systemGray3), lineWidth: 1)
                    )
                }
                
                HStack(spacing: 0) {
                    TextField("Логин или email (student@ulstu.ru)", text: $email)
                        .keyboardType(.emailAddress)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .focused($focusedField, equals: .email)
                        .submitLabel(.next)
                        .onSubmit { focusedField = .password }
                        .onChange(of: email) { _, newValue in
                            let cleaned = sanitizedEmail(newValue)
                            if cleaned != newValue { email = cleaned }
                        }
                        .padding(.horizontal, 14)
                        .padding(.vertical, 13)
                    
                    Button {
                        showLoginHint.toggle()
                    } label: {
                        Image(systemName: "questionmark.circle")
                            .font(.body)
                            .foregroundStyle(themeManager.accentColor)
                            .frame(width: 44, height: 46)
                            .background(Color(.systemGray6))
                    }
                }
                .background(Color(.systemBackground))
                .overlay(
                    RoundedRectangle(cornerRadius: 4)
                        .stroke(Color(.systemGray3), lineWidth: 1)
                )

#if DEBUG
                // В симуляторе ⌘V не всегда работает, поэтому есть кнопка вставки.
                Button {
                    guard let pasted = UIPasteboard.general.string, !pasted.isEmpty else { return }
                    email = sanitizedEmail(pasted)
                    focusedField = .password
                } label: {
                    Label("Вставить из буфера обмена", systemImage: "doc.on.clipboard")
                        .font(.caption.weight(.medium))
                        .foregroundStyle(themeManager.accentColor)
                }
                .buttonStyle(.plain)
                .frame(maxWidth: .infinity, alignment: .leading)
#endif
                
                if showLoginHint {
                    Text("Используйте корпоративную почту УлГТУ или email, указанный при регистрации.")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                
                SecureField("Пароль", text: $password)
                    .textContentType(isRegisterMode ? .newPassword : .password)
                    .keyboardType(.asciiCapable)
                    .textInputAutocapitalization(.never)
                    .focused($focusedField, equals: .password)
                    .submitLabel(.go)
                    .onSubmit { submitCredentials() }
                    .onChange(of: password) { _, newValue in
                        let cleaned = asciiOnly(newValue)
                        if cleaned != newValue { password = cleaned }
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 13)
                    .background(Color(.systemBackground))
                    .overlay(
                        RoundedRectangle(cornerRadius: 4)
                            .stroke(Color(.systemGray3), lineWidth: 1)
                    )

                if isRegisterMode {
                    consentRow
                    Text("На указанную почту придёт код подтверждения — без него вход невозможен.")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                        .multilineTextAlignment(.center)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
            }
            
            if let directionLoadError, isRegisterMode {
                Text(directionLoadError)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
            }
            
            if let error = authViewModel.errorMessage {
                Text(error)
                    .font(.footnote)
                    .foregroundStyle(.red)
                    .multilineTextAlignment(.center)
            }
            
            Button {
                submitCredentials()
            } label: {
                HStack {
                    if authViewModel.isLoading {
                        ProgressView().tint(.white)
                    } else {
                        Text(isRegisterMode ? "Получить код подтверждения" : "Войти")
                            .font(.body.weight(.medium))
                    }
                }
                .foregroundStyle(.white)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 13)
                .background(authViewModel.isLoading ? Color.gray : themeManager.accentColor)
                .clipShape(RoundedRectangle(cornerRadius: 4))
            }
            .disabled(authViewModel.isLoading || (isRegisterMode && !canSubmitRegistration))
            
            Button {
                withAnimation(.easeInOut(duration: 0.2)) {
                    isRegisterMode.toggle()
                    authViewModel.errorMessage = nil
                }
            } label: {
                Text(isRegisterMode ? "Уже есть аккаунт? Войти в личный кабинет" : "Регистрация нового студента / сотрудника")
                    .font(.subheadline.bold())
                    .foregroundStyle(themeManager.accentColor)
            }
            .padding(.top, 4)
        }
        .padding(.horizontal, 24)
    }
    
    // Экран входа в стиле РИТГ.
    private var ritgAuthContent: some View {
        VStack(spacing: 22) {
            VStack(spacing: 12) {
                Text("RUSSIAN IT GROUP")
                    .font(.caption2.bold())
                    .tracking(1.2)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 6)
                    .background(themeManager.softAccentTint)
                    .foregroundStyle(themeManager.accentColor)
                    .clipShape(Capsule())
                
                Text("ООО «РИТГ»")
                    .font(.title.bold())
                
                Text("Корпоративная система оценки компетенций")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
            }
            .padding(.top, 20)
            
            Picker("Режим", selection: $isRegisterMode) {
                Text("Вход").tag(false)
                Text("Регистрация").tag(true)
            }
            .pickerStyle(.segmented)
            
            VStack(spacing: 14) {
                if isRegisterMode {
                    VStack(alignment: .leading, spacing: 6) {
                        Text("ФИО")
                            .font(.caption.weight(.medium))
                            .foregroundStyle(.secondary)
                        TextField("Иванов Иван Иванович", text: $fullName)
                            .textContentType(.name)
                            .padding(14)
                            .brandCardStyle()
                    }
                    
                    VStack(alignment: .leading, spacing: 6) {
                        Text("Отдел / Специализация")
                            .font(.caption.weight(.medium))
                            .foregroundStyle(.secondary)
                        Picker("Направление", selection: $selectedDirectionId) {
                            ForEach(directions) { dir in
                                Text(dir.title).tag(Optional(dir.id))
                            }
                        }
                        .pickerStyle(.menu)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(10)
                        .brandCardStyle()
                    }
                }
                
                VStack(alignment: .leading, spacing: 6) {
                    Text("Электронная почта")
                        .font(.caption.weight(.medium))
                        .foregroundStyle(.secondary)
                    TextField("employee@ritg.ru", text: $email)
                        .keyboardType(.emailAddress)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .focused($focusedField, equals: .email)
                        .submitLabel(.next)
                        .onSubmit { focusedField = .password }
                        .onChange(of: email) { _, newValue in
                            let cleaned = sanitizedEmail(newValue)
                            if cleaned != newValue { email = cleaned }
                        }
                        .padding(14)
                        .brandCardStyle()
                }
                
                VStack(alignment: .leading, spacing: 6) {
                    Text("Пароль")
                        .font(.caption.weight(.medium))
                        .foregroundStyle(.secondary)
                    SecureField("Введите пароль (минимум 8 символов)", text: $password)
                        .textContentType(isRegisterMode ? .newPassword : .password)
                        .keyboardType(.asciiCapable)
                        .textInputAutocapitalization(.never)
                        .focused($focusedField, equals: .password)
                        .submitLabel(.go)
                        .onSubmit { submitCredentials() }
                        .onChange(of: password) { _, newValue in
                            let cleaned = asciiOnly(newValue)
                            if cleaned != newValue { password = cleaned }
                        }
                        .padding(14)
                        .brandCardStyle()
                }

                if isRegisterMode {
                    consentRow
                }
            }
            
            if let directionLoadError, isRegisterMode {
                Text(directionLoadError)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
            }
            
            if let error = authViewModel.errorMessage {
                Text(error)
                    .font(.footnote)
                    .foregroundStyle(.red)
                    .multilineTextAlignment(.center)
            }
            
            Button {
                submitCredentials()
            } label: {
                HStack {
                    if authViewModel.isLoading {
                        ProgressView().tint(.white)
                    } else {
                        Text(isRegisterMode ? "Получить код" : "Войти")
                            .fontWeight(.semibold)
                    }
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 15)
            }
            .buttonStyle(BrandPrimaryButtonStyle(isDisabled: authViewModel.isLoading))
            .disabled(authViewModel.isLoading || (isRegisterMode && !canSubmitRegistration))
        }
        .padding(.horizontal, 20)
    }
}

// Логотип УлГТУ, если картинки нет — рисуем эмблему сами.
struct UlstuEmblemView: View {
    let color: Color
    
    // Показывает картинку или векторную эмблему.
    var body: some View {
        if UIImage(named: "UlstuLogo") != nil {
            Image("UlstuLogo")
                .resizable()
                .scaledToFit()
        } else {
            ZStack {
                Path { path in
                    path.move(to: CGPoint(x: 42, y: 12))
                    path.addLine(to: CGPoint(x: 16, y: 36))
                    path.addLine(to: CGPoint(x: 42, y: 60))
                }
                .stroke(color, style: StrokeStyle(lineWidth: 6, lineCap: .round, lineJoin: .round))
                
                Path { path in
                    path.move(to: CGPoint(x: 16, y: 36))
                    path.addLine(to: CGPoint(x: 16, y: 54))
                }
                .stroke(color, style: StrokeStyle(lineWidth: 2.5, lineCap: .round))
                
                VStack(spacing: 4) {
                    Capsule()
                        .stroke(color, lineWidth: 3)
                        .frame(width: 78, height: 14)
                    
                    HStack(spacing: 6) {
                        ForEach(0..<6, id: \.self) { _ in
                            Rectangle()
                                .fill(color)
                                .frame(width: 5, height: 5)
                        }
                    }
                    
                    Capsule()
                        .stroke(color, lineWidth: 3)
                        .frame(width: 84, height: 12)
                }
                .offset(x: 14)
            }
        }
    }
}

// Лист с вводом кода подтверждения почты.
struct VerificationCodeSheet: View {
    @EnvironmentObject var themeManager: ThemeManager
    @ObservedObject var authViewModel: AuthViewModel
    @State private var code = ""
    
    // Поле кода, подтверждение и повторная отправка.
    var body: some View {
        VStack(spacing: 20) {
            Capsule()
                .fill(Color.secondary.opacity(0.3))
                .frame(width: 40, height: 5)
                .padding(.top, 10)
            
            VStack(spacing: 8) {
                Text("Подтверждение почты")
                    .font(.title3.bold())
                Text("Мы отправили 6-значный код на\n\(authViewModel.pendingEmail)")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
                
                #if DEBUG
                if let debugCode = authViewModel.debugVerificationCode, !debugCode.isEmpty {
                    Text("Dev-код сервера: \(debugCode)")
                        .font(.caption.monospaced())
                        .padding(.horizontal, 10)
                        .padding(.vertical, 4)
                        .background(themeManager.softAccentTint)
                        .foregroundStyle(themeManager.accentColor)
                        .clipShape(Capsule())
                }
                #endif
            }
            
            TextField("000000", text: $code)
                .keyboardType(.numberPad)
                .textContentType(.oneTimeCode)
                .font(.system(size: 30, weight: .bold, design: .monospaced))
                .multilineTextAlignment(.center)
                .padding()
                .brandCardStyle()
                .onChange(of: code) { _, newValue in
                    let digitsOnly = newValue.filter(\.isNumber)
                    if digitsOnly.count > 6 {
                        code = String(digitsOnly.prefix(6))
                    } else if digitsOnly != newValue {
                        code = digitsOnly
                    }
                }
            
            if let error = authViewModel.errorMessage {
                Text(error)
                    .font(.caption)
                    .foregroundStyle(.red)
                    .multilineTextAlignment(.center)
            }
            
            Button {
                Task {
                    await authViewModel.verifyCode(code)
                }
            } label: {
                if authViewModel.isLoading {
                    ProgressView().tint(.white)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 14)
                } else {
                    Text("Подтвердить и создать аккаунт")
                        .fontWeight(.semibold)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 14)
                }
            }
            .buttonStyle(BrandPrimaryButtonStyle(isDisabled: code.count < 6 || authViewModel.isLoading))
            .disabled(code.count < 6 || authViewModel.isLoading)
            
            Button {
                Task {
                    await authViewModel.resendRegistrationCode()
                }
            } label: {
                Text("Отправить код повторно")
                    .font(.footnote.weight(.medium))
                    .foregroundStyle(themeManager.accentColor)
            }
            .disabled(authViewModel.isLoading)
            
            Spacer()
        }
        .padding(.horizontal, 24)
        .background(themeManager.backgroundColor)
    }
}
