import Flutter
import UIKit

/// Statement files opened into the app from another app's share sheet reach it here, not in the
/// AppDelegate: this app uses scenes (#119, see SharedStatement in AppDelegate.swift).
class SceneDelegate: FlutterSceneDelegate {
  override func scene(
    _ scene: UIScene,
    willConnectTo session: UISceneSession,
    options connectionOptions: UIScene.ConnectionOptions
  ) {
    super.scene(scene, willConnectTo: session, options: connectionOptions)
    // Always called at launch: also what sweeps leftovers from Documents/Inbox.
    SharedStatement.launched(with: connectionOptions.urlContexts.map { $0.url })
  }

  override func scene(_ scene: UIScene, openURLContexts URLContexts: Set<UIOpenURLContext>) {
    super.scene(scene, openURLContexts: URLContexts)
    SharedStatement.receive(URLContexts.map { $0.url })
  }
}
