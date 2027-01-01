import 'package:flutter/material.dart';
import 'screens/desk_screen.dart';
import 'screens/player_screen.dart';
import 'screens/review_screen.dart';
import 'screens/settings_screen.dart';
import 'state/tutor_controller.dart';
import 'theme/artefact_theme.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  runApp(const CourseraTutorApp());
}

class CourseraTutorApp extends StatefulWidget {
  const CourseraTutorApp({super.key});

  @override
  State<CourseraTutorApp> createState() => _CourseraTutorAppState();
}

class _CourseraTutorAppState extends State<CourseraTutorApp> {
  final TutorController _ctrl = TutorController();

  @override
  void initState() {
    super.initState();
    _ctrl.init();
  }

  @override
  void dispose() {
    _ctrl.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'Coursera Tutor',
      debugShowCheckedModeBanner: false,
      theme: buildArtefactTheme(Brightness.light),
      darkTheme: buildArtefactTheme(Brightness.dark),
      themeMode: ThemeMode.system,
      home: AnimatedBuilder(
        animation: _ctrl,
        builder: (context, _) => _MainShell(ctrl: _ctrl),
      ),
    );
  }
}

class _MainShell extends StatelessWidget {
  final TutorController ctrl;
  const _MainShell({required this.ctrl});

  @override
  Widget build(BuildContext context) {
    final wide = MediaQuery.of(context).size.width >= 840;
    final due = ctrl.dueSm2Cards.length;

    final body = IndexedStack(
      index: ctrl.primaryTabIndex,
      children: [
        DeskScreen(ctrl: ctrl),
        PlayerScreen(ctrl: ctrl),
        ReviewScreen(ctrl: ctrl),
        SettingsScreen(ctrl: ctrl),
      ],
    );

    return Scaffold(
      appBar: ctrl.isFullscreen
          ? null
          : AppBar(
              title: Row(
                children: [
                  Container(
                    width: 26,
                    height: 26,
                    alignment: Alignment.center,
                    decoration: BoxDecoration(color: Theme.of(context).colorScheme.primary, borderRadius: BorderRadius.circular(7)),
                    child: const Text('CT', style: TextStyle(color: Colors.white, fontSize: 11, fontWeight: FontWeight.w900)),
                  ),
                  const SizedBox(width: 10),
                  Expanded(
                    child: Text(
                      ctrl.activeCourse?.title ?? 'Coursera Tutor',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(fontWeight: FontWeight.w800, fontSize: 16),
                    ),
                  ),
                ],
              ),
            ),
      body: Column(
        children: [
          if (ctrl.bannerMessage != null)
            MaterialBanner(
              content: Text(ctrl.bannerMessage!),
              leading: const SizedBox(width: 16, height: 16, child: CircularProgressIndicator(strokeWidth: 2)),
              actions: const [SizedBox.shrink()],
            ),
          Expanded(
            child: wide && !ctrl.isFullscreen
                ? Row(
                    children: [
                      NavigationRail(
                        selectedIndex: ctrl.primaryTabIndex,
                        onDestinationSelected: ctrl.setPrimaryTab,
                        labelType: NavigationRailLabelType.all,
                        destinations: [
                          const NavigationRailDestination(icon: Icon(Icons.dashboard_outlined), selectedIcon: Icon(Icons.dashboard), label: Text('Desk')),
                          const NavigationRailDestination(icon: Icon(Icons.play_circle_outline), selectedIcon: Icon(Icons.play_circle), label: Text('Player')),
                          NavigationRailDestination(
                            icon: Badge(isLabelVisible: due > 0, label: Text('$due'), child: const Icon(Icons.auto_awesome_outlined)),
                            selectedIcon: const Icon(Icons.auto_awesome),
                            label: const Text('Review'),
                          ),
                          const NavigationRailDestination(icon: Icon(Icons.tune_outlined), selectedIcon: Icon(Icons.tune), label: Text('Settings')),
                        ],
                      ),
                      const VerticalDivider(width: 1),
                      Expanded(child: body),
                    ],
                  )
                : body,
          ),
        ],
      ),
      bottomNavigationBar: (wide || ctrl.isFullscreen)
          ? null
          : NavigationBar(
              selectedIndex: ctrl.primaryTabIndex,
              onDestinationSelected: ctrl.setPrimaryTab,
              destinations: [
                const NavigationDestination(icon: Icon(Icons.dashboard_outlined), selectedIcon: Icon(Icons.dashboard), label: 'Desk'),
                const NavigationDestination(icon: Icon(Icons.play_circle_outline), selectedIcon: Icon(Icons.play_circle), label: 'Player'),
                NavigationDestination(
                  icon: Badge(isLabelVisible: due > 0, label: Text('$due'), child: const Icon(Icons.auto_awesome_outlined)),
                  selectedIcon: const Icon(Icons.auto_awesome),
                  label: 'Review',
                ),
                const NavigationDestination(icon: Icon(Icons.tune_outlined), selectedIcon: Icon(Icons.tune), label: 'Settings'),
              ],
            ),
    );
  }
}
