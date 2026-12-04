import Foundation

final class DraftStorageService {
    static let shared = DraftStorageService()
    private init() {}
    
    private var draftsDirectory: URL {
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first!
        let dir = docs.appendingPathComponent("TestDrafts", isDirectory: true)
        if !FileManager.default.fileExists(atPath: dir.path) {
            try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        }
        return dir
    }
    
    private func fileURL(for subjectId: UUID) -> URL {
        draftsDirectory.appendingPathComponent("\(subjectId.uuidString).json")
    }
    
    func saveDrafts(subjectId: UUID, answers: [UUID: String]) {
        let stringDict = Dictionary(uniqueKeysWithValues: answers.map { ($0.key.uuidString, $0.value) })
        if let data = try? JSONEncoder().encode(stringDict) {
            try? data.write(to: fileURL(for: subjectId), options: .atomic)
        }
    }
    
    func loadDrafts(subjectId: UUID) -> [UUID: String] {
        let url = fileURL(for: subjectId)
        guard let data = try? Data(contentsOf: url),
              let stringDict = try? JSONDecoder().decode([String: String].self, from: data) else {
            return [:]
        }
        
        var result: [UUID: String] = [:]
        for (key, value) in stringDict {
            if let uuid = UUID(uuidString: key) {
                result[uuid] = value
            }
        }
        return result
    }
    
    func clearDrafts(subjectId: UUID) {
        try? FileManager.default.removeItem(at: fileURL(for: subjectId))
    }
}
