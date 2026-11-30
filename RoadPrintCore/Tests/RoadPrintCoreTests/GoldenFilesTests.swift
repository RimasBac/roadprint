import Testing

@Test func thumbnailAveragesCellsPerChannel() {
    // 4×2 RGBA. Left 2×2 block: R = 10, 20, 30, 40 (mean 25). Right 2×2 block: all (100, 0, 0).
    let left: [[UInt8]] = [[10, 0, 0, 255], [20, 0, 0, 255], [30, 0, 0, 255], [40, 0, 0, 255]]
    let red: [UInt8] = [100, 0, 0, 255]
    let rgba: [UInt8] = left[0] + left[1] + red + red + left[2] + left[3] + red + red
    let thumb = GoldenFiles.Thumbnail.make(rgba: rgba, width: 4, height: 2, cols: 2)
    #expect(thumb.rows == 1)
    #expect(thumb.rgb == [25, 0, 0, 100, 0, 0])
}
