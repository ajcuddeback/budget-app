import Flutter
import UIKit
import UserNotifications

@main
@objc class AppDelegate: FlutterAppDelegate, FlutterImplicitEngineDelegate {
  override func application(
    _ application: UIApplication,
    didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?
  ) -> Bool {
    // Card reminders (flutter_local_notifications): shown while the app is open, and a tap
    // reaches Dart (lib/core/platform/reminders.dart).
    UNUserNotificationCenter.current().delegate = self as? UNUserNotificationCenterDelegate
    return super.application(application, didFinishLaunchingWithOptions: launchOptions)
  }

  func didInitializeImplicitFlutterEngine(_ engineBridge: FlutterImplicitEngineBridge) {
    GeneratedPluginRegistrant.register(with: engineBridge.pluginRegistry)
    guard let registrar = engineBridge.pluginRegistry.registrar(forPlugin: "BudgetOwlPlatform")
    else { return }
    let messenger = registrar.messenger()
    FlutterMethodChannel(name: AppDelegate.clipboardChannel, binaryMessenger: messenger)
      .setMethodCallHandler { [weak self] call, result in
        guard let self = self else {
          result(FlutterError(code: "unavailable", message: nil, details: nil))
          return
        }
        self.handleClipboard(call, result: result)
      }
    FlutterMethodChannel(name: AppDelegate.filesChannel, binaryMessenger: messenger)
      .setMethodCallHandler { call, result in
        guard call.method == AppDelegate.pickerInbox else {
          result(FlutterMethodNotImplemented)
          return
        }
        result(AppDelegate.pickerInboxPaths())
      }
    // A statement shared or opened from another app (#119): see SharedStatement below.
    SharedStatement.register(messenger: messenger)
    // The device's IANA time zone name (lib/features/admin/data/admin_repository.dart).
    FlutterMethodChannel(name: "app.budgetowl/time", binaryMessenger: messenger)
      .setMethodCallHandler { call, result in
        guard call.method == "zone" else {
          result(FlutterMethodNotImplemented)
          return
        }
        result(TimeZone.current.identifier)
      }
  }

  // MARK: The clipboard (lib/core/platform/sensitive_clipboard.dart)

  static let clipboardChannel = "app.budgetowl/clipboard"
  static let setSensitive = "setSensitive"
  static let clearIfUnchanged = "clearIfUnchanged"

  /// How long a copied credential lives on the pasteboard (SensitiveClipboard.iosExpiry).
  static let expiry: TimeInterval = 10 * 60

  /// A credential the person chose to copy (an invitation link): localOnly, so Universal
  /// Clipboard never carries it to their other devices, and expiring by itself after ten minutes.
  /// The receipt is the pasteboard's changeCount right after the copy, kept by Dart and handed
  /// back (round 6, V2): nothing about a copy lives here, and the system keeps the count across
  /// launches. Taking it back compares changeCount, which reads nothing: no "Allow Paste?"
  /// prompt (iOS 16+), and it works while the app is in the background. Needs checking on a
  /// device.
  private func handleClipboard(_ call: FlutterMethodCall, result: @escaping FlutterResult) {
    let pasteboard = UIPasteboard.general
    switch call.method {
    case AppDelegate.setSensitive:
      guard let arguments = call.arguments as? [String: Any],
        let text = arguments["text"] as? String
      else {
        result(FlutterError(code: "bad_arguments", message: nil, details: nil))
        return
      }
      pasteboard.setItems(
        [["public.utf8-plain-text": text]],
        options: [
          .localOnly: true,
          .expirationDate: Date().addingTimeInterval(AppDelegate.expiry),
        ])
      result(["changeCount": pasteboard.changeCount])
    case AppDelegate.clearIfUnchanged:
      guard let arguments = call.arguments as? [String: Any],
        let changeCount = arguments["changeCount"] as? Int
      else {
        result("changed")
        return
      }
      guard pasteboard.changeCount == changeCount else {
        result("changed")
        return
      }
      pasteboard.items = []
      result("cleared")
    default:
      result(FlutterMethodNotImplemented)
    }
  }

  // MARK: The picker's copies (lib/core/storage/temp_files.dart)

  static let filesChannel = "app.budgetowl/files"
  static let pickerInbox = "pickerInbox"

  /// file_selector_ios opens documents "as a copy", into tmp/<bundle id>-Inbox/. Dart's temporary
  /// directory is Library/Caches, so the sweep is told both: tmp/ itself, and that folder in it.
  static func pickerInboxPaths() -> [String: String]? {
    guard let bundle = Bundle.main.bundleIdentifier else { return nil }
    let temporary = URL(fileURLWithPath: NSTemporaryDirectory(), isDirectory: true)
    return [
      "temporary": temporary.path,
      "inbox": temporary.appendingPathComponent("\(bundle)-Inbox", isDirectory: true).path,
    ]
  }
}

// MARK: A statement shared from another app (lib/core/platform/shared_file.dart, #119)

/// A bank's CSV, OFX, QFX or QIF export shared or opened into Budget Owl. Info.plist claims those
/// types only, and sets LSSupportsOpeningDocumentsInPlace to NO, so iOS hands over a COPY in
/// `Documents/Inbox/` (or `tmp/<bundle id>-Inbox/`). This reads that copy into memory (stopping at 5 MiB + 1 byte: over the cap
/// is a "tooLarge" answer, never a truncated file), **deletes it**, and keeps only the bytes, in
/// memory, until Dart takes them. Anything else left in the Inbox is swept at launch.
///
/// Guards: a file URL only, and only a file inside this app's own `Documents/Inbox` (the URL is
/// never trusted to name any other path); only the four statement extensions; the name is cleaned
/// to a short base name; expected failures are typed answers, not errors. Needs checking on a
/// device: nothing here runs in the tests.
enum SharedStatement {
  static let channelName = "app.budgetowl/shared_file"
  static let take = "take"
  static let arrived = "arrived"
  static let maxBytes = 5 * 1024 * 1024
  static let extensions: Set<String> = ["csv", "ofx", "qfx", "qif"]

  /// The newest share's answer, until Dart takes it. Touched on the main queue only.
  private static var pending: [String: Any]?
  private static var channel: FlutterMethodChannel?
  private static let queue = DispatchQueue(label: "app.budgetowl.shared-statement")

  static func register(messenger: FlutterBinaryMessenger) {
    let channel = FlutterMethodChannel(name: channelName, binaryMessenger: messenger)
    self.channel = channel
    channel.setMethodCallHandler { call, result in
      guard call.method == take else {
        result(FlutterMethodNotImplemented)
        return
      }
      let answer = pending
      pending = nil
      result(answer)
    }
  }

  /// Where the system may put a document it opens as a copy. Current iOS can use either: the
  /// classic `Documents/Inbox`, or `tmp/<bundle id>-Inbox` (where file_selector's copies go, see
  /// `pickerInboxPaths`). Both are trusted, with the same check, and both are swept.
  private static var inboxes: [URL] {
    var roots = [
      FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        .appendingPathComponent("Inbox", isDirectory: true)
    ]
    if let bundle = Bundle.main.bundleIdentifier {
      roots.append(
        URL(fileURLWithPath: NSTemporaryDirectory(), isDirectory: true)
          .appendingPathComponent("\(bundle)-Inbox", isDirectory: true))
    }
    return roots
  }

  /// Links resolved on both sides of every comparison (`/var` and `/private/var`).
  private static func canonical(_ url: URL) -> String {
    url.resolvingSymlinksInPath().standardizedFileURL.path
  }

  private static func isInInbox(_ url: URL) -> Bool {
    guard url.isFileURL else { return false }
    let path = canonical(url)
    return inboxes.contains { path.hasPrefix(canonical($0) + "/") }
  }

  /// Scene start-up: sweeps both Inboxes of everything except what this launch was opened with
  /// (that is read next), then handles it like any later share.
  static func launched(with urls: [URL]) {
    let keep = Set(urls.filter(isInInbox).map(canonical))
    queue.async {
      for inbox in inboxes {
        let entries =
          (try? FileManager.default.contentsOfDirectory(at: inbox, includingPropertiesForKeys: nil))
          ?? []
        for entry in entries where !keep.contains(canonical(entry)) {
          // A link is removed as a link; nothing is followed.
          try? FileManager.default.removeItem(at: entry)
        }
      }
    }
    receive(urls)
  }

  /// Files the system opened into the app. The newest wins; the others are deleted unread.
  static func receive(_ urls: [URL]) {
    let copies = urls.filter(isInInbox)
    guard let newest = copies.last else { return }
    queue.async {
      for older in copies.dropLast() { try? FileManager.default.removeItem(at: older) }
      let answer = read(newest)
      try? FileManager.default.removeItem(at: newest)
      DispatchQueue.main.async {
        pending = answer
        channel?.invokeMethod(arrived, arguments: nil)
      }
    }
  }

  private static func read(_ url: URL) -> [String: Any] {
    guard extensions.contains(url.pathExtension.lowercased()) else { return ["error": "unsupported"] }
    do {
      let handle = try FileHandle(forReadingFrom: url)
      defer { try? handle.close() }
      let data = try handle.read(upToCount: maxBytes + 1) ?? Data()
      if data.count > maxBytes { return ["error": "tooLarge"] }
      return ["name": cleanName(url.lastPathComponent), "bytes": FlutterStandardTypedData(bytes: data)]
    } catch {
      return ["error": "unreadable"]
    }
  }

  /// A base name only: no control, format (direction override) or path characters, at most 100
  /// characters, never empty. Only its extension is used, and it is never sent anywhere.
  static func cleanName(_ raw: String) -> String {
    let base = raw.split(whereSeparator: { $0 == "/" || $0 == "\\" }).last.map(String.init) ?? ""
    var kept = String.UnicodeScalarView()
    for scalar in base.unicodeScalars {
      if kept.count >= 100 { break }
      switch scalar.properties.generalCategory {
      case .control, .format, .surrogate, .unassigned: continue
      default: break
      }
      if "/\\:*?\"<>|".unicodeScalars.contains(scalar) { continue }
      kept.append(scalar)
    }
    let name = String(kept).trimmingCharacters(in: .whitespaces)
      .drop(while: { $0 == "." })
    return name.isEmpty ? "statement" : String(name)
  }
}
