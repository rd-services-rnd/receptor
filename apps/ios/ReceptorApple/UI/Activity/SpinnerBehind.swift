import UIKit

@MainActor
enum SpinnerBehind {
    static func add(to controller: UIViewController) {
        guard let page = controller.view else {
            return
        }
        let spinner = UIActivityIndicatorView(style: .medium)
        spinner.accessibilityElementsHidden = true
        spinner.translatesAutoresizingMaskIntoConstraints = false
        page.insertSubview(spinner, at: 0)
        NSLayoutConstraint.activate([
            spinner.centerXAnchor.constraint(equalTo: page.centerXAnchor),
            spinner.centerYAnchor.constraint(equalTo: page.centerYAnchor),
        ])
        spinner.startAnimating()
    }
}
