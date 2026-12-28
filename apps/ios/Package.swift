// swift-tools-version: 6.4

import PackageDescription

let package = Package(
    name: "Receptor",
    platforms: [
        .iOS("26.0"),
        .macOS(.v15),
    ],
    products: [
        .library(
            name: "ReceptorProtocol",
            targets: ["ReceptorProtocol"]
        ),
        .library(
            name: "ReceptorCore",
            targets: ["ReceptorCore"]
        ),
    ],
    dependencies: [
        .package(url: "https://github.com/apple/swift-crypto.git", exact: "5.2.0"),
    ],
    targets: [
        .target(
            name: "ReceptorProtocol"
        ),
        .target(
            name: "ReceptorCore",
            dependencies: [
                "ReceptorProtocol",
                .product(name: "Crypto", package: "swift-crypto", condition: .when(platforms: [.linux])),
            ]
        ),
        .target(
            name: "ConnectionDiagnostics",
            dependencies: ["ReceptorCore"],
            path: "ReceptorApple/Diagnostics"
        ),
        .testTarget(
            name: "ReceptorProtocolTests",
            dependencies: ["ReceptorProtocol"]
        ),
        .testTarget(
            name: "ReceptorCoreTests",
            dependencies: [
                "ReceptorCore",
                "ConnectionDiagnostics",
                "ReceptorProtocol",
                .product(name: "Crypto", package: "swift-crypto", condition: .when(platforms: [.linux])),
            ]
        ),
    ]
)
