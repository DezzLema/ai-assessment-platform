import Foundation
import os

private let apiLogger = Logger(subsystem: "aiplat", category: "api")

extension Notification.Name {
    static let apiSessionExpired = Notification.Name("apiSessionExpired")
}

// Ошибки сетевых запросов.
enum APIError: LocalizedError {
    case invalidURL
    case unauthorized
    case serverError(statusCode: Int, code: String?, message: String?)
    case decodingError(String)
    case networkFailure(Error)
    
    var errorDescription: String? {
        switch self {
        case .invalidURL:
            return "Некорректный адрес сервера."
        case .unauthorized:
            return "Сессия истекла. Пожалуйста, войдите заново."
        case .serverError(let statusCode, _, let message):
            // Текст сервера показываем, только если он на русском, иначе сообщение по статусу.
            if let message, APIError.isRussian(message) {
                return message
            }
            return APIError.statusMessage(for: statusCode)
        case .decodingError:
            return "Ошибка обработки данных от сервера. Попробуйте позже."
        case .networkFailure:
            return "Нет подключения к серверу. Проверьте сеть и попробуйте снова."
        }
    }

    // Есть ли в строке русские буквы.
    static func isRussian(_ text: String) -> Bool {
        text.unicodeScalars.contains {
            (0x0410...0x044F).contains($0.value) || $0.value == 0x0401 || $0.value == 0x0451
        }
    }

    // Сообщение по HTTP-статусу, если сервер не прислал понятный текст.
    static func statusMessage(for statusCode: Int) -> String {
        switch statusCode {
        case 400: return "Некорректный запрос. Проверьте введённые данные."
        case 401: return "Требуется вход в систему. Войдите снова."
        case 403: return "Недостаточно прав для этого действия."
        case 404: return "Запрошенные данные не найдены."
        case 405: return "Это действие сейчас недоступно."
        case 409: return "Не удалось выполнить действие из-за конфликта данных. Обновите экран."
        case 419: return "Сессия устарела. Обновите страницу и попробуйте снова."
        case 422: return "Проверьте правильность заполнения полей."
        case 423: return "Аккаунт заблокирован."
        case 429: return "Слишком много запросов. Попробуйте позже."
        case 500...599: return "Сервер временно недоступен. Попробуйте позже."
        default: return "Не удалось выполнить запрос. Попробуйте позже."
        }
    }
}

// Методы HTTP.
enum HTTPMethod: String {
    case get = "GET"
    case post = "POST"
    case put = "PUT"
    case patch = "PATCH"
    case delete = "DELETE"
}

// Запросы к API, загрузка и скачивание файлов.
final class APIClient {
    static let shared = APIClient()
    
    private let session: URLSession
    private let decoder: JSONDecoder
    private let encoder: JSONEncoder
    
    init() {
        let config = URLSessionConfiguration.default
        config.timeoutIntervalForRequest = 60
        config.timeoutIntervalForResource = 180
        config.waitsForConnectivity = false
        self.session = URLSession(configuration: config)
        
        self.decoder = JSONDecoder()
        self.encoder = JSONEncoder()
    }
    
    // Выполняет JSON-запрос и декодирует ответ. GET повторяется при ошибке сети.
    func request<T: Decodable>(
        endpoint: String,
        method: HTTPMethod = .get,
        queryItems: [URLQueryItem]? = nil,
        body: Encodable? = nil,
        requiresAuth: Bool = true,
        retries: Int? = nil
    ) async throws -> T {
        let url = try buildURL(endpoint: endpoint, queryItems: queryItems)
        
        var request = URLRequest(url: url)
        request.httpMethod = method.rawValue
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        
        if requiresAuth, let token = KeychainManager.shared.read(for: .accessToken), !token.isEmpty {
            request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        }
        
        if let body {
            request.httpBody = try encoder.encode(AnyEncodable(body))
        }
        
        let maxAttempts = (retries ?? (method == .get ? 2 : 0)) + 1
        var lastError: Error?
        
        for attempt in 1...maxAttempts {
            do {
                let (data, response) = try await session.data(for: request)
                return try handleResponse(
                    data: data,
                    response: response,
                    decodeAs: T.self,
                    requiresAuth: requiresAuth
                )
            } catch let apiError as APIError {
                apiLogger.error("Запрос \(method.rawValue, privacy: .public) \(endpoint, privacy: .public): \(apiError.localizedDescription, privacy: .public)")
                throw apiError
            } catch {
                lastError = error
                if attempt < maxAttempts {
                    try? await Task.sleep(for: .milliseconds(400 * attempt))
                }
            }
        }
        
        let failure = lastError ?? URLError(.cannotConnectToHost)
        apiLogger.error("Сеть недоступна: \(method.rawValue, privacy: .public) \(endpoint, privacy: .public): \(String(describing: failure), privacy: .public)")
        throw APIError.networkFailure(failure)
    }
    
    // Запрос без тела ответа (204 или пустой 200).
    func requestVoid(
        endpoint: String,
        method: HTTPMethod = .post,
        queryItems: [URLQueryItem]? = nil,
        body: Encodable? = nil,
        requiresAuth: Bool = true
    ) async throws {
        let url = try buildURL(endpoint: endpoint, queryItems: queryItems)
        
        var request = URLRequest(url: url)
        request.httpMethod = method.rawValue
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        
        if requiresAuth, let token = KeychainManager.shared.read(for: .accessToken), !token.isEmpty {
            request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        }
        
        if let body {
            request.httpBody = try encoder.encode(AnyEncodable(body))
        }
        
        let (data, response): (Data, URLResponse)
        do {
            (data, response) = try await session.data(for: request)
        } catch {
            apiLogger.error("Сеть недоступна: \(method.rawValue, privacy: .public) \(endpoint, privacy: .public): \(String(describing: error), privacy: .public)")
            throw APIError.networkFailure(error)
        }
        
        guard let httpResponse = response as? HTTPURLResponse else {
            throw APIError.serverError(statusCode: 0, code: nil, message: nil)
        }
        
        if httpResponse.statusCode == 401 {
            // 401 на вызове без авторизации — это ответ сервера, а не истёкшая сессия.
            if requiresAuth {
                handleUnauthorized()
                throw APIError.unauthorized
            }
            throw parseServerError(statusCode: httpResponse.statusCode, data: data)
        }
        
        guard (200...299).contains(httpResponse.statusCode) else {
            throw parseServerError(statusCode: httpResponse.statusCode, data: data)
        }
    }
    
    // Загружает файл через multipart/form-data.
    func uploadMultipart<T: Decodable>(
        endpoint: String,
        fileURL: URL,
        fieldName: String = "file",
        fields: [String: String] = [:]
    ) async throws -> T {
        let url = try buildURL(endpoint: endpoint, queryItems: nil)
        let boundary = "Boundary-\(UUID().uuidString)"
        
        var request = URLRequest(url: url)
        request.httpMethod = HTTPMethod.post.rawValue
        request.setValue("multipart/form-data; boundary=\(boundary)", forHTTPHeaderField: "Content-Type")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        
        if let token = KeychainManager.shared.read(for: .accessToken), !token.isEmpty {
            request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        }
        
        let accessing = fileURL.startAccessingSecurityScopedResource()
        defer {
            if accessing { fileURL.stopAccessingSecurityScopedResource() }
        }
        
        let fileData = try Data(contentsOf: fileURL)
        let fileName = fileURL.lastPathComponent
        let mimeType = detectMimeType(for: fileURL.pathExtension)
        
        var body = Data()
        for (key, value) in fields {
            body.append("--\(boundary)\r\n".data(using: .utf8)!)
            body.append("Content-Disposition: form-data; name=\"\(key)\"\r\n\r\n".data(using: .utf8)!)
            body.append("\(value)\r\n".data(using: .utf8)!)
        }
        
        body.append("--\(boundary)\r\n".data(using: .utf8)!)
        body.append("Content-Disposition: form-data; name=\"\(fieldName)\"; filename=\"\(fileName)\"\r\n".data(using: .utf8)!)
        body.append("Content-Type: \(mimeType)\r\n\r\n".data(using: .utf8)!)
        body.append(fileData)
        body.append("\r\n--\(boundary)--\r\n".data(using: .utf8)!)
        
        request.httpBody = body
        
        let (data, response): (Data, URLResponse)
        do {
            (data, response) = try await session.data(for: request)
        } catch {
            apiLogger.error("Сеть недоступна (загрузка файла) \(endpoint, privacy: .public): \(String(describing: error), privacy: .public)")
            throw APIError.networkFailure(error)
        }
        
        return try handleResponse(data: data, response: response, decodeAs: T.self)
    }
    
    // Скачивает файл и возвращает данные вместе с именем из заголовка.
    func downloadFile(endpoint: String) async throws -> (Data, String?) {
        let url = try buildURL(endpoint: endpoint, queryItems: nil)
        
        var request = URLRequest(url: url)
        request.httpMethod = HTTPMethod.get.rawValue
        if let token = KeychainManager.shared.read(for: .accessToken), !token.isEmpty {
            request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        }
        
        let (data, response): (Data, URLResponse)
        do {
            (data, response) = try await session.data(for: request)
        } catch {
            apiLogger.error("Сеть недоступна (скачивание) \(endpoint, privacy: .public): \(String(describing: error), privacy: .public)")
            throw APIError.networkFailure(error)
        }
        
        guard let httpResponse = response as? HTTPURLResponse else {
            throw APIError.serverError(statusCode: 0, code: nil, message: nil)
        }
        
        if httpResponse.statusCode == 401 {
            handleUnauthorized()
            throw APIError.unauthorized
        }
        
        guard (200...299).contains(httpResponse.statusCode) else {
            throw parseServerError(statusCode: httpResponse.statusCode, data: data)
        }
        
        return (data, httpResponse.suggestedFilename)
    }
    
    // Собирает URL из базового адреса, пути и query-параметров.
    private func buildURL(endpoint: String, queryItems: [URLQueryItem]?) throws -> URL {
        let baseURL = OrganizationBrand.current.baseURL
        let cleanEndpoint = endpoint.hasPrefix("/") ? String(endpoint.dropFirst()) : endpoint
        
        guard var components = URLComponents(url: baseURL.appendingPathComponent(cleanEndpoint), resolvingAgainstBaseURL: true) else {
            throw APIError.invalidURL
        }
        if let queryItems, !queryItems.isEmpty {
            components.queryItems = queryItems
        }
        guard let url = components.url else {
            throw APIError.invalidURL
        }
        return url
    }
    
    // Проверяет статус ответа и декодирует тело.
    private func handleResponse<T: Decodable>(
        data: Data,
        response: URLResponse,
        decodeAs type: T.Type,
        requiresAuth: Bool = true
    ) throws -> T {
        guard let httpResponse = response as? HTTPURLResponse else {
            throw APIError.serverError(statusCode: 0, code: nil, message: nil)
        }
        
        if httpResponse.statusCode == 401 {
            if requiresAuth {
                handleUnauthorized()
                throw APIError.unauthorized
            }
            throw parseServerError(statusCode: httpResponse.statusCode, data: data)
        }
        
        guard (200...299).contains(httpResponse.statusCode) else {
            throw parseServerError(statusCode: httpResponse.statusCode, data: data)
        }
        
        do {
            return try decoder.decode(T.self, from: data)
        } catch {
            apiLogger.error("Ошибка декодирования ответа: \(error.localizedDescription, privacy: .public)")
            throw APIError.decodingError(error.localizedDescription)
        }
    }
    
    // Разбирает ошибку сервера в формате JSON.
    private func parseServerError(statusCode: Int, data: Data) -> APIError {
        if let payload = try? decoder.decode(APIErrorPayload.self, from: data) {
            let message = payload.formattedDescription
            apiLogger.error("HTTP \(statusCode, privacy: .public) code=\(payload.code ?? "-", privacy: .public) message=\(message, privacy: .public)")
            return .serverError(
                statusCode: statusCode,
                code: payload.code,
                message: message
            )
        }
        let rawText = String(data: data, encoding: .utf8) ?? ""
        apiLogger.error("HTTP \(statusCode, privacy: .public) не-JSON ответ: \(rawText.prefix(500), privacy: .public)")
        return .serverError(statusCode: statusCode, code: nil, message: nil)
    }
    
    // Сбрасывает токены и сообщает об истёкшей сессии.
    private func handleUnauthorized() {
        KeychainManager.shared.clearAllTokens()
        DispatchQueue.main.async {
            NotificationCenter.default.post(name: .apiSessionExpired, object: nil)
        }
    }
    
    // MIME-тип по расширению файла.
    private func detectMimeType(for ext: String) -> String {
        switch ext.lowercased() {
        case "pdf": return "application/pdf"
        case "txt": return "text/plain"
        case "md": return "text/markdown"
        case "doc": return "application/msword"
        case "docx": return "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        case "ppt": return "application/vnd.ms-powerpoint"
        case "pptx": return "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        default: return "application/octet-stream"
        }
    }
}

// Оборачивает любой Encodable, чтобы передать его как тело запроса.
private struct AnyEncodable: Encodable {
    private let encodeClosure: (Encoder) throws -> Void

    init(_ wrapped: Encodable) {
        self.encodeClosure = { encoder in
            try wrapped.encode(to: encoder)
        }
    }

    func encode(to encoder: Encoder) throws {
        try encodeClosure(encoder)
    }
}
