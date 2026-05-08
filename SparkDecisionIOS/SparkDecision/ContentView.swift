import SwiftUI

struct ContentView: View {
    enum Tab: Hashable { case single, batch, trips, settings }

    @State private var selected: Tab = .single
    // One BatchModel for the lifetime of the app so OCR + entries persist across tab swaps.
    @State private var batchModel = BatchModel()

    var body: some View {
        TabView(selection: $selected) {
            NavigationStack {
                SingleOfferView()
            }
            .tabItem { Label("Single", systemImage: "tag") }
            .tag(Tab.single)

            NavigationStack {
                BatchView(model: batchModel)
            }
            .tabItem { Label("Batch", systemImage: "square.stack.3d.up") }
            .tag(Tab.batch)

            NavigationStack {
                TripsView()
            }
            .tabItem { Label("Trips", systemImage: "clock.arrow.circlepath") }
            .tag(Tab.trips)

            NavigationStack {
                SettingsView()
            }
            .tabItem { Label("Settings", systemImage: "gearshape") }
            .tag(Tab.settings)
        }
    }
}

#Preview {
    ContentView()
        .modelContainer(for: [Trip.self], inMemory: true)
}
