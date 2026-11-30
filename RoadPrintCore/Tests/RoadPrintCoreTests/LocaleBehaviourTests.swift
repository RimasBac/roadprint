import Foundation
import Testing
@testable import RoadPrintCore

// Card text is upper-cased with a fixed German locale, so ß becomes SS on every device.
@Test func cardUppercaseExpandsSharpS() {
    #expect(CardText.uppercased("Straße über") == "STRASSE ÜBER")
}

// Fails when Foundation runs without ICU locale data (a risk on Android, design Problem 2):
// only ICU's Turkish tailoring maps i to dotted İ.
@Test func icuLocaleTailoringIsPresent() {
    #expect("istanbul".uppercased(with: Locale(identifier: "tr_TR")) == "İSTANBUL")
}
