import SwiftUI
import UIKit
import ComposeApp

private struct SharedComposeViewController: UIViewControllerRepresentable {
    let documents: StarlingIdentityDocuments

    func makeUIViewController(context: Context) -> UIViewController {
        var directory = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("Starling", isDirectory: true)
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? directory.setResourceValues(values)
        return MainViewControllerKt.MainViewController(dataDirectory: directory.path, documents: documents)
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

struct StarlingRootView: View {
    @State private var identityDocuments = StarlingIdentityDocuments()

    var body: some View {
        SharedComposeViewController(documents: identityDocuments)
            .ignoresSafeArea()
    }
}
