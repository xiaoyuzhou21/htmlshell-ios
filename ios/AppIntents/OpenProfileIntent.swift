// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free,
// commercial use requires the author's written permission.
//
// App Intents action for Shortcuts/Siri (iOS 16+). App Intents
// are Swift-only and must live in the main app target, so this
// file is NOT part of the Linux Objective-C build: add it to
// an Xcode build of the app to expose "打开星坞配置" in
// Shortcuts. The shipped build instead donates an
// NSUserActivity + dynamic quick action from
// window.StarDock.addShortcut() (see ios/main.m), which needs
// no Swift. When this intent runs it parks the profile id in
// standard defaults; the host consumes it on becoming active.
import AppIntents
import Foundation

@available(iOS 16.0, *)
struct OpenStarDockProfileIntent: AppIntent {
    static var title: LocalizedStringResource = "打开星坞配置"
    static var description = IntentDescription(
        "打开星坞并直达指定配置")
    static var openAppWhenRun: Bool = true

    @Parameter(title: "配置 ID")
    var profileId: String

    func perform() async throws -> some IntentResult {
        UserDefaults.standard.set(profileId,
                                  forKey: "shell.intentOpenProfile")
        return .result()
    }
}

@available(iOS 16.0, *)
struct StarDockShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: OpenStarDockProfileIntent(),
            phrases: ["用 \(.applicationName) 打开配置"],
            shortTitle: "打开星坞配置",
            systemImageName: "star.fill")
    }
}
