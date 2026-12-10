import SwiftUI
import SwiftData

private struct PublicDirectionsResponseDto: Decodable {
    struct Item: Decodable {
        let id: String
        let name: String
    }
    let data: [Item]
}

struct AuthView: View {
    @EnvironmentObject var themeManager: ThemeManager
    @ObservedObject var authViewModel: AuthViewModel
    
    @State private var isRegisterMode = false
    @State private var fullName = ""
    @State private var email = ""
    @State private var password = ""
    @State private var directions: [Direction] = []
    @State private var selectedDirectionId: UUID?
    @State private var showLoginHint = false
    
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
    
    private func loadDirections() async {
        // Сначала пробуем загрузить актуальные направления с сервера
        if let response: PublicDirectionsResponseDto = try? await APIClient.shared.request(
            endpoint: "/api/directions",
            method: .get,
            requiresAuth: false
        ) {
            let mapped = response.data.enumerated().compactMap { idx, item -> Direction? in
                guard let uuid = UUID(uuidString: item.id) else { return nil }
                return Direction(id: uuid, code: nil, title: item.name, description: nil, sortOrder: idx, isActive: true)
            }
            if !mapped.isEmpty {
                directions = mapped
                if selectedDirectionId == nil {
                    selectedDirectionId = mapped.first?.id
                }
                return
            }
        }
        
        // Fallback: кэш SwiftData или локальный список бренда
        let descriptor = FetchDescriptor<CachedDirectionEntity>(sortBy: [SortDescriptor(\.sortOrder)])
        if let cached = try? LocalDatabaseManager.shared.context.fetch(descriptor), !cached.isEmpty {
            directions = cached.map { $0.toDomain() }
        } else {
            directions = OrganizationBrand.current.availableDirections.enumerated().map { idx, title in
                Direction(id: UUID(), code: nil, title: title, description: nil, sortOrder: idx, isActive: true)
            }
        }
        if selectedDirectionId == nil {
            selectedDirectionId = directions.first?.id
        }
    }
    
    // MARK: - Экран входа/регистрации в стиле СДО УлГТУ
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
                
                if showLoginHint {
                    Text("Используйте корпоративную почту УлГТУ или email, указанный при регистрации.")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                
                SecureField("Пароль", text: $password)
                    .textContentType(isRegisterMode ? .newPassword : .password)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 13)
                    .background(Color(.systemBackground))
                    .overlay(
                        RoundedRectangle(cornerRadius: 4)
                            .stroke(Color(.systemGray3), lineWidth: 1)
                    )
            }
            
            if let error = authViewModel.errorMessage {
                Text(error)
                    .font(.footnote)
                    .foregroundStyle(.red)
                    .multilineTextAlignment(.center)
            }
            
            Button {
                Task {
                    if isRegisterMode {
                        await authViewModel.register(
                            fullName: fullName,
                            email: email,
                            password: password,
                            directionId: selectedDirectionId
                        )
                    } else {
                        await authViewModel.login(email: email, password: password)
                    }
                }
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
            .disabled(authViewModel.isLoading)
            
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
    
    // MARK: - Экран входа/регистрации в стиле РИТГ (ritg.ru)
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
                        .padding(14)
                        .brandCardStyle()
                }
                
                VStack(alignment: .leading, spacing: 6) {
                    Text("Пароль")
                        .font(.caption.weight(.medium))
                        .foregroundStyle(.secondary)
                    SecureField("Введите пароль (минимум 6 символов)", text: $password)
                        .textContentType(isRegisterMode ? .newPassword : .password)
                        .padding(14)
                        .brandCardStyle()
                }
            }
            
            if let error = authViewModel.errorMessage {
                Text(error)
                    .font(.footnote)
                    .foregroundStyle(.red)
                    .multilineTextAlignment(.center)
            }
            
            Button {
                Task {
                    if isRegisterMode {
                        await authViewModel.register(
                            fullName: fullName,
                            email: email,
                            password: password,
                            directionId: selectedDirectionId
                        )
                    } else {
                        await authViewModel.login(email: email, password: password)
                    }
                }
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
            .disabled(authViewModel.isLoading)
        }
        .padding(.horizontal, 20)
    }
}

struct UlstuEmblemView: View {
    let color: Color
    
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

struct VerificationCodeSheet: View {
    @EnvironmentObject var themeManager: ThemeManager
    @ObservedObject var authViewModel: AuthViewModel
    @State private var code = ""
    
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
