import CJNI
import Foundation
import SpikeFacade

// JNI exports for com.rimasbac.roadprint.spike.CoreBridge (docs/designs/android-phase0-spike.md, item 15).
// Only byte arrays cross the bridge. Every Swift error becomes a java.lang.RuntimeException.

public typealias Env = UnsafeMutablePointer<JNIEnv?>

final class BridgeState: @unchecked Sendable {
    let lock = NSLock()
    var indexes: SpikeFacade.Indexes?
    var brenner: SpikeFacade.BrennerJob?
}

let state = BridgeState()

struct BridgeError: Error, CustomStringConvertible {
    let description: String
}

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

func fail(_ env: Env, _ error: Error) {
    guard let jni = env.pointee?.pointee, let cls = jni.FindClass!(env, "java/lang/RuntimeException") else { return }
    _ = jni.ThrowNew!(env, cls, String(describing: error))
}

@_cdecl("Java_com_rimasbac_roadprint_spike_CoreBridge_loadIndexes")
public func loadIndexes(_ env: Env, _ thiz: jobject?, _ places: jbyteArray?, _ roads: jbyteArray?, _ areas: jbyteArray?) {
    do {
        let indexes = try SpikeFacade.loadIndexes(places: data(env, places), roads: data(env, roads), areas: data(env, areas))
        state.lock.withLock { state.indexes = indexes }
    } catch {
        fail(env, error)
    }
}

@_cdecl("Java_com_rimasbac_roadprint_spike_CoreBridge_processGpx")
public func processGpx(_ env: Env, _ thiz: jobject?, _ gpx: jbyteArray?) -> jbyteArray? {
    do {
        guard let indexes = state.lock.withLock({ state.indexes }) else { throw BridgeError(description: "indexes not loaded") }
        return array(env, try SpikeFacade.processGPX(data(env, gpx), indexes: indexes))
    } catch {
        fail(env, error)
        return nil
    }
}

@_cdecl("Java_com_rimasbac_roadprint_spike_CoreBridge_prepareBrenner")
public func prepareBrenner(_ env: Env, _ thiz: jobject?) {
    do {
        let job = try SpikeFacade.prepareBrenner()
        state.lock.withLock { state.brenner = job }
    } catch {
        fail(env, error)
    }
}

/// 8 bytes of header (width, height as big-endian Int32), then the RGBA pixels.
@_cdecl("Java_com_rimasbac_roadprint_spike_CoreBridge_renderBrenner")
public func renderBrenner(_ env: Env, _ thiz: jobject?) -> jbyteArray? {
    guard let job = state.lock.withLock({ state.brenner }) else {
        fail(env, BridgeError(description: "brenner not prepared"))
        return nil
    }
    let render = SpikeFacade.render(job)
    var out = Data(capacity: 8 + render.rgba.count)
    for value in [render.width, render.height] {
        withUnsafeBytes(of: Int32(value).bigEndian) { out.append(contentsOf: $0) }
    }
    out.append(contentsOf: render.rgba)
    return array(env, out)
}
