import Foundation

/// The JSON coding settings for the export format (docs/data-format.md).
/// Dates are ISO 8601 UTC with millisecond precision on write (sub-millisecond
/// parts are dropped); whole-second dates are also read.
public enum ExportJSON {
    public static func encoder() -> JSONEncoder {
        let encoder = JSONEncoder()
        let formatter = DateFormatterBox(fractional: true)
        encoder.dateEncodingStrategy = .custom { date, enc in
            var container = enc.singleValueContainer()
            try container.encode(formatter.string(from: date))
        }
        encoder.outputFormatting = [.sortedKeys, .prettyPrinted, .withoutEscapingSlashes]
        return encoder
    }

    public static func decoder() -> JSONDecoder {
        let decoder = JSONDecoder()
        let fractional = DateFormatterBox(fractional: true)
        let whole = DateFormatterBox(fractional: false)
        decoder.dateDecodingStrategy = .custom { dec in
            let container = try dec.singleValueContainer()
            let string = try container.decode(String.self)
            if let date = fractional.date(from: string) ?? whole.date(from: string) {
                return date
            }
            throw DecodingError.dataCorruptedError(
                in: container, debugDescription: "Invalid ISO 8601 date: \(string)")
        }
        return decoder
    }

    // Reuse a formatter across all timestamps in a document. The strategies are
    // Sendable but ISO8601DateFormatter isn't, so serialize access within each coder.
    private final class DateFormatterBox: @unchecked Sendable {
        private let lock = NSLock()
        private let formatter = ISO8601DateFormatter()

        init(fractional: Bool) {
            formatter.formatOptions = fractional
                ? [.withInternetDateTime, .withFractionalSeconds]
                : [.withInternetDateTime]
        }

        func string(from date: Date) -> String {
            lock.withLock { formatter.string(from: date) }
        }

        func date(from string: String) -> Date? {
            lock.withLock { formatter.date(from: string) }
        }
    }
}
