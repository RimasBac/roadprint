import AVFoundation
import CoreTransferable
import UIKit
import UniformTypeIdentifiers

/// A video the driver picked as the Print card's backdrop, copied out of Photos into a temporary file.
struct PrintMovie: Transferable {
    let url: URL

    static var transferRepresentation: some TransferRepresentation {
        FileRepresentation(contentType: .movie) { SentTransferredFile($0.url) } importing: { received in
            let ext = received.file.pathExtension.isEmpty ? "mov" : received.file.pathExtension
            let copy = FileManager.default.temporaryDirectory.appendingPathComponent("RoadPrint-backdrop-\(UUID().uuidString).\(ext)")
            try FileManager.default.copyItem(at: received.file, to: copy)
            return PrintMovie(url: copy)
        }
    }
}

/// The Print card over the driver's own video (board, 2026-12-07): the video fills 1080 × 1920 (cropped, not
/// letterboxed), the transparent Print picture lies on every frame, the sound is kept, and at most the first
/// `maxSeconds` are used. Made on the phone with AVFoundation; nothing is uploaded.
enum PrintVideo {
    static let maxSeconds = 60.0
    static let size = CGSize(width: 1080, height: 1920)

    enum Failure: Error { case noVideoTrack, noExportSession }

    /// The video's first frame, upright: the preview backdrop and what picks the card's ink.
    static func firstFrame(_ url: URL) async -> UIImage? {
        let generator = AVAssetImageGenerator(asset: AVURLAsset(url: url))
        generator.appliesPreferredTrackTransform = true
        generator.maximumSize = size
        guard let (image, _) = try? await generator.image(at: .zero) else { return nil }
        return UIImage(cgImage: image)
    }

    /// Writes the card over the video to a temporary .mp4 and returns its URL.
    nonisolated static func export(video url: URL, overlay: CGImage) async throws -> URL {
        let asset = AVURLAsset(url: url)
        guard let source = try await asset.loadTracks(withMediaType: .video).first else { throw Failure.noVideoTrack }
        let duration = try await asset.load(.duration)
        let range = CMTimeRange(start: .zero, duration: CMTimeMinimum(duration, CMTime(seconds: maxSeconds, preferredTimescale: 600)))

        let composition = AVMutableComposition()
        guard let video = composition.addMutableTrack(withMediaType: .video, preferredTrackID: kCMPersistentTrackID_Invalid) else {
            throw Failure.noVideoTrack
        }
        try video.insertTimeRange(range, of: source, at: .zero)
        if let sound = try await asset.loadTracks(withMediaType: .audio).first,
           let audio = composition.addMutableTrack(withMediaType: .audio, preferredTrackID: kCMPersistentTrackID_Invalid) {
            try? audio.insertTimeRange(range, of: sound, at: .zero)
        }

        // Upright, then scaled to fill 1080 × 1920 and centred: a landscape clip is cropped at its sides.
        let (natural, transform, rate) = try await source.load(.naturalSize, .preferredTransform, .nominalFrameRate)
        let turned = CGRect(origin: .zero, size: natural).applying(transform)
        let upright = CGSize(width: abs(turned.width), height: abs(turned.height))
        let scale = max(size.width / upright.width, size.height / upright.height)
        let placed = transform
            .concatenating(CGAffineTransform(translationX: -turned.minX, y: -turned.minY))
            .concatenating(CGAffineTransform(scaleX: scale, y: scale))
            .concatenating(CGAffineTransform(translationX: (size.width - upright.width * scale) / 2,
                                             y: (size.height - upright.height * scale) / 2))
        let layer = AVMutableVideoCompositionLayerInstruction(assetTrack: video)
        layer.setTransform(placed, at: .zero)
        let instruction = AVMutableVideoCompositionInstruction()
        instruction.timeRange = CMTimeRange(start: .zero, duration: range.duration)
        instruction.layerInstructions = [layer]

        let videoComposition = AVMutableVideoComposition()
        videoComposition.renderSize = size
        videoComposition.frameDuration = CMTime(value: 1, timescale: CMTimeScale(min(max(rate.rounded(), 24), 60)))
        videoComposition.instructions = [instruction]
        let frame = CGRect(origin: .zero, size: size)
        let parent = CALayer()
        parent.frame = frame
        let videoLayer = CALayer()
        videoLayer.frame = frame
        let card = CALayer()
        card.frame = frame
        card.contents = overlay
        card.contentsGravity = .resize
        parent.addSublayer(videoLayer)
        parent.addSublayer(card)
        videoComposition.animationTool = AVVideoCompositionCoreAnimationTool(postProcessingAsVideoLayer: videoLayer, in: parent)

        let out = FileManager.default.temporaryDirectory.appendingPathComponent("RoadPrint-print-video.mp4")
        try? FileManager.default.removeItem(at: out)
        guard let session = AVAssetExportSession(asset: composition, presetName: AVAssetExportPresetHighestQuality) else {
            throw Failure.noExportSession
        }
        session.videoComposition = videoComposition
        try await session.export(to: out, as: .mp4)
        return out
    }
}
