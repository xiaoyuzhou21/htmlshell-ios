// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free,
// commercial use requires the author's written permission.
//
// StarDock home-screen widget (WidgetKit). Content pages push
// {title, text, url} via window.StarDock.updateWidget(); the
// host writes them into the App Group suite and this timeline
// reads them back. Building this extension needs Xcode's
// Swift toolchain (macOS): ios/build.sh embeds it when run on
// macOS with BUILD_WIDGET=1 (or auto when swiftc is present),
// and skips it on the Linux Objective-C chain, where
// capabilities().widget honestly stays false. Signing must
// carry the App Group entitlement on both app and extension
// (see ios/StarDock.entitlements / StarDockWidget.entitlements).
import SwiftUI
import WidgetKit

private func mainBundleID() -> String {
    let own = Bundle.main.bundleIdentifier ?? "com.mystar.htmlshell.widget"
    if own.hasSuffix(".widget") {
        return String(own.dropLast(".widget".count))
    }
    return own
}

private func sharedDefaults() -> UserDefaults? {
    UserDefaults(suiteName: "group." + mainBundleID())
}

struct StarDockEntry: TimelineEntry {
    let date: Date
    let title: String
    let text: String
    let url: String
    let profileId: String
}

struct StarDockProvider: TimelineProvider {
    private func currentEntry() -> StarDockEntry {
        let defaults = sharedDefaults()
        return StarDockEntry(
            date: Date(),
            title: defaults?.string(forKey: "widget.title")
                ?? "星坞 StarDock",
            text: defaults?.string(forKey: "widget.text")
                ?? "打开星坞，内容页推送后这里会更新",
            url: defaults?.string(forKey: "widget.url") ?? "",
            profileId: defaults?.string(forKey: "widget.profileId")
                ?? "")
    }

    func placeholder(in context: Context) -> StarDockEntry {
        StarDockEntry(date: Date(), title: "星坞 StarDock",
                      text: "打开星坞，内容页推送后这里会更新",
                      url: "", profileId: "")
    }

    func getSnapshot(in context: Context,
                     completion: @escaping (StarDockEntry) -> Void) {
        completion(currentEntry())
    }

    func getTimeline(in context: Context,
                     completion: @escaping (Timeline<StarDockEntry>) -> Void) {
        // The ObjC host cannot call WidgetCenter (Swift-only),
        // so refresh on a 15-minute policy; pushes appear by
        // the next timeline reload at the latest.
        let next = Calendar.current.date(
            byAdding: .minute, value: 15, to: Date()) ?? Date()
        completion(Timeline(entries: [currentEntry()],
                            policy: .after(next)))
    }
}

struct StarDockWidgetView: View {
    var entry: StarDockEntry

    private var openURL: URL? {
        if entry.url.hasPrefix("https://") ||
            entry.url.hasPrefix("http://") {
            return URL(string: entry.url)
        }
        guard !entry.profileId.isEmpty else { return nil }
        // Clone builds register stardock<N>:// (bundle id suffix).
        let suffix = mainBundleID()
            .replacingOccurrences(of: "com.mystar.htmlshell",
                                  with: "")
        let scheme = "stardock" + suffix
        let encoded = entry.profileId.addingPercentEncoding(
            withAllowedCharacters: .alphanumerics
                .union(CharacterSet(charactersIn: "-._~")))
            ?? entry.profileId
        return URL(string: "\(scheme)://open?profile=\(encoded)")
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(entry.title.isEmpty ? "星坞 StarDock" : entry.title)
                .font(.headline)
                .foregroundColor(Color(red: 1.0, green: 0.91,
                                       blue: 0.66))
                .lineLimit(1)
            Text(entry.text)
                .font(.subheadline)
                .foregroundColor(Color(red: 0.92, green: 0.95,
                                       blue: 1.0))
                .lineLimit(3)
            Spacer(minLength: 0)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity,
               alignment: .topLeading)
        .padding(14)
        .background(LinearGradient(
            colors: [Color(red: 0.11, green: 0.31, blue: 0.49),
                     Color(red: 0.03, green: 0.10, blue: 0.19)],
            startPoint: .topLeading, endPoint: .bottomTrailing))
        .widgetURL(openURL)
    }
}

@main
struct StarDockWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "StarDockWidget",
                            provider: StarDockProvider()) { entry in
            StarDockWidgetView(entry: entry)
        }
        .configurationDisplayName("星坞小组件")
        .description("显示星坞内容页推送的标题与文字，点按直达对应配置")
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}
