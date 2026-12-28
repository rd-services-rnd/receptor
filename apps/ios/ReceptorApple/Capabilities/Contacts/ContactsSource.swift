import Foundation
import ReceptorCore

protocol ContactsSource: IosAccessSource, ContactStoring {
    func search(_ search: ContactSearch, limit: Int) throws -> [ContactCard]
}
