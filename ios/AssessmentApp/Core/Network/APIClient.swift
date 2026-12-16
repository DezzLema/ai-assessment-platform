import Foundation

extension Notification.Name {
    static let apiSessionExpired = Notification.Name("apiSessionExpired")
}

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
            if let message, !message.isEmpty {
                return message
            }
            return "Ошибка сервера (код \(statusCode))."
        case .decodingError(let detail):
            #if DEBUG
            return "Ошибка обработки данных от сервера: \(detail)"
            #else
            return "Ошибка обработки данных от сервера."
            #endif
        case .networkFailure:
            return "Нет подключения к серверу. Проверьте сеть и попробуйте снова."
        }
    }
}

enum HTTPMethod: String {
    case get = "GET"
    case post = "POST"
    case put = "PUT"
    case patch = "PATCH"
    case delete = "DELETE"
}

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
    
    // MARK: - Основной JSON-запрос
    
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
                throw apiError
            } catch {
                lastError = error
                if attempt < maxAttempts {
                    try? await Task.sleep(for: .milliseconds(400 * attempt))
                }
            }
        }
        
        throw APIError.networkFailure(lastError ?? URLError(.cannotConnectToHost))
    }
    
    // MARK: - Запрос без тела ответа (204 No Content / пустой 200)
    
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
    
    // MARK: - Multipart Upload (загрузка учебных материалов)
    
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
            throw APIError.networkFailure(error)
        }
        
        return try handleResponse(data: data, response: response, decodeAs: T.self)
    }
    
    // MARK: - Скачивание файла материала
    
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
    
    // MARK: - Вспомогательные методы
    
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
            throw APIError.decodingError(error.localizedDescription)
        }
    }
    
    private func parseServerError(statusCode: Int, data: Data) -> APIError {
        if let payload = try? decoder.decode(APIErrorPayload.self, from: data) {
            return .serverError(
                statusCode: statusCode,
                code: payload.code,
                message: payload.formattedDescription
            )
        }
        let rawText = String(data: data, encoding: .utf8)
        return .serverError(statusCode: statusCode, code: nil, message: rawText)
    }
    
    private func handleUnauthorized() {
        KeychainManager.shared.clearAllTokens()
        DispatchQueue.main.async {
            NotificationCenter.default.post(name: .apiSessionExpired, object: nil)
        }
    }
    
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
