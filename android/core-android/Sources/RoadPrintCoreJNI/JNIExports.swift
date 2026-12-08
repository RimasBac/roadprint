#if os(Android)
import AndroidCore
import CJNI
import Foundation
import RoadPrintCore

// JNI exports for com.rimasbac.roadprint.core.Core (docs/designs/android-app-0.1.md).
// Thin shims over AndroidCore: byte arrays and strings in, byte arrays out.
// Every Swift error becomes a java.lang.RuntimeException; the return value is then ignored.

public typealias Env = UnsafeMutablePointer<JNIEnv?>

let core = AndroidCore()

func data(_ env: Env, _ array: jbyteArray?) -> Data {
    guard let array, let jni = env.pointee?.pointee else { return Data() }
    let count = Int(jni.GetArrayLength!(env, array))
    var out = Data(count: count)
    out.withUnsafeMutableBytes { raw in
        if let base = raw.baseAddress?.assumingMemoryBound(to: jbyte.self) {
            jni.GetByteArrayRegion!(env, array, 0, jsize(count), base)
        }
    }
    return out
}

func array(_ env: Env, _ bytes: Data) -> jbyteArray? {
    guard let jni = env.pointee?.pointee, let out = jni.NewByteArray!(env, jsize(bytes.count)) else { return nil }
    bytes.withUnsafeBytes { raw in
        if let base = raw.baseAddress?.assumingMemoryBound(to: jbyte.self) {
            jni.SetByteArrayRegion!(env, out, 0, jsize(bytes.count), base)
        }
    }
    return out
}

func string(_ env: Env, _ value: jstring?) -> String {
    guard let value, let jni = env.pointee?.pointee, let chars = jni.GetStringUTFChars!(env, value, nil) else { return "" }
    defer { jni.ReleaseStringUTFChars!(env, value, chars) }
    return String(cString: chars)
}

func fail(_ env: Env, _ error: Error) {
    guard let jni = env.pointee?.pointee, let cls = jni.FindClass!(env, "java/lang/RuntimeException") else { return }
    // Import errors become keys ("import:corrupt"); the app maps them to its own strings.
    let message: String
    switch error as? ImportError {
    case .newerVersion?: message = "import:newerVersion"
    case .notARoadPrintFile?: message = "import:notARoadPrintFile"
    case .corrupt?: message = "import:corrupt"
    case .empty?: message = "import:empty"
    case nil: message = String(describing: error)
    }
    _ = jni.ThrowNew!(env, cls, message)
}

/// Runs `body`; on a Swift error throws it to Java and returns nil.
func bytes(_ env: Env, _ body: () throws -> Data) -> jbyteArray? {
    do { return array(env, try body()) } catch { fail(env, error); return nil }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_open")
public func coreOpen(_ env: Env, _ thiz: jobject?, _ dir: jstring?, _ places: jbyteArray?, _ roads: jbyteArray?, _ areas: jbyteArray?) -> jbyteArray? {
    bytes(env) { try core.open(directory: string(env, dir), places: data(env, places), roads: data(env, roads), areas: data(env, areas)) }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_start")
public func coreStart(_ env: Env, _ thiz: jobject?) -> jbyteArray? {
    bytes(env) { try core.start() }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_recording")
public func coreRecording(_ env: Env, _ thiz: jobject?) -> jbyteArray? {
    bytes(env) { try core.recording() }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_addFixes")
public func coreAddFixes(_ env: Env, _ thiz: jobject?, _ fixes: jbyteArray?) -> jint {
    do { return jint(try core.addFixes(data(env, fixes))) } catch { fail(env, error); return 0 }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_endAtStop")
public func coreEndAtStop(_ env: Env, _ thiz: jobject?) -> jbyteArray? {
    bytes(env) { try core.endAtStop() }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_endAtLastPoint")
public func coreEndAtLastPoint(_ env: Env, _ thiz: jobject?) -> jbyteArray? {
    bytes(env) { try core.endAtLastPoint() }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_overview")
public func coreOverview(_ env: Env, _ thiz: jobject?, _ unit: jstring?) -> jbyteArray? {
    bytes(env) { try core.overview(unit: string(env, unit)) }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_shareCard")
public func coreShareCard(_ env: Env, _ thiz: jobject?, _ id: jstring?, _ unit: jstring?, _ style: jstring?,
                          _ areaFormat: jstring?, _ timeZone: jstring?, _ hideElevation: jboolean, _ hidden: jbyteArray?) -> jbyteArray? {
    bytes(env) {
        try core.shareCard(id: string(env, id), unit: string(env, unit), style: string(env, style),
                           areaFormat: string(env, areaFormat), timeZone: string(env, timeZone),
                           hideElevation: hideElevation != 0, hidden: data(env, hidden))
    }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_myMap")
public func coreMyMap(_ env: Env, _ thiz: jobject?, _ unit: jstring?, _ filter: jbyteArray?, _ pro: jboolean,
                      _ width: jdouble, _ timeZone: jstring?) -> jbyteArray? {
    bytes(env) {
        try core.myMap(unit: string(env, unit), filter: data(env, filter), pro: pro != 0, width: width, timeZone: string(env, timeZone))
    }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_myMapCard")
public func coreMyMapCard(_ env: Env, _ thiz: jobject?, _ unit: jstring?, _ filter: jbyteArray?, _ pro: jboolean,
                          _ timeZone: jstring?) -> jbyteArray? {
    bytes(env) { try core.myMapCard(unit: string(env, unit), filter: data(env, filter), pro: pro != 0, timeZone: string(env, timeZone)) }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_yearCard")
public func coreYearCard(_ env: Env, _ thiz: jobject?, _ unit: jstring?, _ year: jint, _ scene: jboolean,
                         _ timeZone: jstring?) -> jbyteArray? {
    bytes(env) { try core.yearCard(unit: string(env, unit), year: Int(year), scene: scene != 0, timeZone: string(env, timeZone)) }
}

/// Measures card text with the app's fonts: calls `Core.ink(text, family, weight, size, tracking)` → float[4]
/// (x, width, top, bottom). Used only on the calling JNI thread, inside one export.
final class JNIMeasurer: CardTextMeasuring, @unchecked Sendable {
    private let env: Env
    private let cls: jclass
    private let method: jmethodID
    private var cache: [String: CardInkBox] = [:]

    init?(_ env: Env) {
        guard let jni = env.pointee?.pointee, let cls = jni.FindClass!(env, "com/rimasbac/roadprint/core/Core"),
              let method = jni.GetStaticMethodID!(env, cls, "ink", "(Ljava/lang/String;Ljava/lang/String;IFF)[F") else { return nil }
        self.env = env
        self.cls = cls
        self.method = method
    }

    func ink(_ text: String, style: CardTextStyle) -> CardInkBox {
        let key = "\(style.family)|\(style.weight)|\(style.size)|\(style.tracking)|\(text)"
        if let box = cache[key] { return box }
        guard let jni = env.pointee?.pointee else { return .empty }
        let jtext = jni.NewStringUTF!(env, text)
        let jfamily = jni.NewStringUTF!(env, style.family)
        var args = [jvalue(l: jtext), jvalue(l: jfamily), jvalue(i: jint(style.weight)), jvalue(f: jfloat(style.size)), jvalue(f: jfloat(style.tracking))]
        let result = args.withUnsafeMutableBufferPointer { jni.CallStaticObjectMethodA!(env, cls, method, $0.baseAddress) }
        var out = [jfloat](repeating: 0, count: 4)
        if let result {
            jni.GetFloatArrayRegion!(env, result, 0, 4, &out)
            jni.DeleteLocalRef!(env, result)
        }
        jni.DeleteLocalRef!(env, jtext)
        jni.DeleteLocalRef!(env, jfamily)
        let box = out[1] <= 0 ? CardInkBox.empty : CardInkBox(x: Double(out[0]), width: Double(out[1]), top: Double(out[2]), bottom: Double(out[3]))
        cache[key] = box
        return box
    }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_printLayout")
public func corePrintLayout(_ env: Env, _ thiz: jobject?, _ id: jstring?, _ strings: jbyteArray?, _ ink: jstring?,
                            _ hiddenBlocks: jbyteArray?, _ hiddenStats: jbyteArray?, _ timeZone: jstring?) -> jbyteArray? {
    bytes(env) {
        guard let measurer = JNIMeasurer(env) else { throw AndroidCore.AndroidCoreError.badInput("measurer") }
        let hidden = (try? JSONSerialization.jsonObject(with: data(env, hiddenStats)) as? [String]) ?? []
        let blocks = (try? JSONSerialization.jsonObject(with: data(env, hiddenBlocks)) as? [String]) ?? []
        return try core.printLayout(id: string(env, id), strings: data(env, strings), ink: string(env, ink), hiddenBlocks: blocks,
                                    hiddenStats: hidden, timeZone: string(env, timeZone), measurer: measurer)
    }
}

/// A Java byte[] as [UInt8], copied once (the Terrain land cover is about 44 MB).
func uint8s(_ env: Env, _ array: jbyteArray?) -> [UInt8] {
    guard let array, let jni = env.pointee?.pointee else { return [] }
    let count = Int(jni.GetArrayLength!(env, array))
    return [UInt8](unsafeUninitializedCapacity: count) { buffer, initialized in
        if let base = buffer.baseAddress {
            base.withMemoryRebound(to: jbyte.self, capacity: count) { jni.GetByteArrayRegion!(env, array, 0, jsize(count), $0) }
        }
        initialized = count
    }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_terrainPlan")
public func coreTerrainPlan(_ env: Env, _ thiz: jobject?, _ id: jstring?, _ timeZone: jstring?) -> jbyteArray? {
    bytes(env) { try core.terrainPlan(id: string(env, id), timeZone: string(env, timeZone)) }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_terrainRender")
public func coreTerrainRender(_ env: Env, _ thiz: jobject?, _ id: jstring?, _ strings: jbyteArray?, _ tiles: jbyteArray?,
                              _ landCover: jbyteArray?, _ landWidth: jint, _ landHeight: jint, _ timeZone: jstring?) -> jbyteArray? {
    bytes(env) {
        guard let measurer = JNIMeasurer(env) else { throw AndroidCore.AndroidCoreError.badInput("measurer") }
        let land = TerrainLandCover(width: Int(landWidth), height: Int(landHeight), rgb: uint8s(env, landCover))
        return try core.terrainRender(id: string(env, id), timeZone: string(env, timeZone), strings: data(env, strings),
                                      tiles: data(env, tiles), landCover: land, measurer: measurer)
    }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_exportNames")
public func coreExportNames(_ env: Env, _ thiz: jobject?) -> jbyteArray? {
    bytes(env) { try core.exportNames() }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_exportJSON")
public func coreExportJSON(_ env: Env, _ thiz: jobject?, _ appVersion: jstring?) -> jbyteArray? {
    bytes(env) { try core.exportJSON(appVersion: string(env, appVersion)) }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_exportGPX")
public func coreExportGPX(_ env: Env, _ thiz: jobject?) -> jbyteArray? {
    bytes(env) { try core.exportGPX() }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_importPreview")
public func coreImportPreview(_ env: Env, _ thiz: jobject?, _ file: jbyteArray?, _ name: jstring?) -> jbyteArray? {
    bytes(env) { try core.importPreview(data(env, file), fileName: string(env, name)) }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_applyImport")
public func coreApplyImport(_ env: Env, _ thiz: jobject?) -> jint {
    do { return jint(try core.applyImport()) } catch { fail(env, error); return 0 }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_cancelImport")
public func coreCancelImport(_ env: Env, _ thiz: jobject?) {
    core.cancelImport()
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_deleteAll")
public func coreDeleteAll(_ env: Env, _ thiz: jobject?) {
    do { try core.deleteAll() } catch { fail(env, error) }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_flush")
public func coreFlush(_ env: Env, _ thiz: jobject?) {
    do { try core.flush() } catch { fail(env, error) }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_end")
public func coreEnd(_ env: Env, _ thiz: jobject?, _ atMs: jlong) -> jbyteArray? {
    bytes(env) { try core.end(atMs: Int64(atMs)) }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_list")
public func coreList(_ env: Env, _ thiz: jobject?, _ unit: jstring?) -> jbyteArray? {
    bytes(env) { try core.list(unit: string(env, unit)) }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_detail")
public func coreDetail(_ env: Env, _ thiz: jobject?, _ id: jstring?, _ unit: jstring?, _ width: jdouble, _ height: jdouble,
                       _ areaFormat: jstring?) -> jbyteArray? {
    bytes(env) {
        try core.detail(id: string(env, id), unit: string(env, unit), width: Double(width), height: Double(height),
                        areaFormat: string(env, areaFormat))
    }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_defaultUnit")
public func coreDefaultUnit(_ env: Env, _ thiz: jobject?, _ region: jstring?) -> jbyteArray? {
    bytes(env) { Data(AndroidCore.defaultUnit(region: string(env, region)).utf8) }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_delete")
public func coreDelete(_ env: Env, _ thiz: jobject?, _ id: jstring?) {
    do { try core.delete(id: string(env, id)) } catch { fail(env, error) }
}

@_cdecl("Java_com_rimasbac_roadprint_core_Core_importFile")
public func coreImportFile(_ env: Env, _ thiz: jobject?, _ file: jbyteArray?, _ name: jstring?) -> jbyteArray? {
    bytes(env) { try core.importFile(data(env, file), fileName: string(env, name)) }
}
#endif
