enum HttpNames {
    enum Header {
        static let authorization = "Authorization"
        static let contentType = "Content-Type"
    }

    enum Status {
        static let ok = 200
        static let noContent = 204
        static let badRequest = 400
        static let unauthorized = 401
        static let notFound = 404
    }
}
