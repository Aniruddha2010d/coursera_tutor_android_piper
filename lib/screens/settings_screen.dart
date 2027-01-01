import 'package:file_picker/file_picker.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import '../engine/stage_painter.dart';
import '../engine/tmd_compiler.dart';
import '../models/course_models.dart';
import '../state/tutor_controller.dart';
import '../theme/artefact_theme.dart';

class SettingsScreen extends StatelessWidget {
  final TutorController ctrl;
  const SettingsScreen({super.key, required this.ctrl});

  Future<void> _importModelZip(BuildContext context) async {
    final res = await FilePicker.platform.pickFiles(type: FileType.any);
    final path = res?.files.single.path;
    if (path == null) return;
    final ok = await ctrl.voice.importModelArchive(path);
    await ctrl.refreshNativeTelemetry();
    if (context.mounted) {
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(ok ? 'Voice model imported' : 'Voice model import unsupported on this platform')));
    }
  }

  @override
  Widget build(BuildContext context) {
    final tones = ArtefactTones.of(context);
    final snap = ctrl.ttsSnapshot;
    final rustInfo = (ctrl.diagnostics['rustCore'] as Map?) ?? const {};
    final labels = snap.speakerLabels;

    return ListView(
      padding: const EdgeInsets.all(16),
      children: [
        Row(
          children: [
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text('Settings & Engine', style: Theme.of(context).textTheme.headlineSmall?.copyWith(fontWeight: FontWeight.w800)),
                  const Text('Neural voice models, hardware A/V sync, stage visuals & diagnostics'),
                ],
              ),
            ),
            Container(
              padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 4),
              decoration: BoxDecoration(color: tones.sageBg, borderRadius: BorderRadius.circular(8), border: Border.all(color: tones.sageBorder)),
              child: Text('100% OFFLINE', style: TextStyle(fontSize: 11, fontWeight: FontWeight.w800, color: tones.sageInk)),
            ),
          ],
        ),
        const SizedBox(height: 16),

        // 1. Neural Voice Engine
        _SettingsCard(
          tones: tones,
          title: 'Neural Voice Engine (Shredded Kokoro / Piper)',
          trailing: OutlinedButton(onPressed: () => _importModelZip(context), child: const Text('+ Import .zip')),
          children: [
            if (ctrl.models.isEmpty)
              Text('Active: ${snap.modelName} (${snap.backend})', style: Theme.of(context).textTheme.bodySmall)
            else
              for (final m in ctrl.models)
                ListTile(
                  dense: true,
                  contentPadding: EdgeInsets.zero,
                  title: Text(m.displayName, style: const TextStyle(fontWeight: FontWeight.w700)),
                  subtitle: Text('${m.backend.toUpperCase()} · ${m.sizeMb} MB${m.isBundled ? " · Built-in Shredded" : ""}'),
                  trailing: FilledButton.tonal(onPressed: () => ctrl.voice.selectModel(m.rootDir), child: const Text('Use')),
                ),
            const SizedBox(height: 8),
            Row(
              children: [
                const Text('Speaker Voice', style: TextStyle(fontWeight: FontWeight.w600)),
                const Spacer(),
                DropdownButton<int>(
                  value: ctrl.settings.speakerId.clamp(0, (snap.numSpeakers - 1).clamp(0, 99)),
                  items: [
                    for (int i = 0; i < (snap.numSpeakers > 0 ? snap.numSpeakers : 1); i++)
                      DropdownMenuItem(value: i, child: Text(i < labels.length ? labels[i] : 'Voice #$i')),
                  ],
                  onChanged: (v) { if (v != null) ctrl.setSpeakerId(v); },
                ),
              ],
            ),
          ],
        ),

        // 2. Hardware Voice-to-Time Sync Calibration
        _SettingsCard(
          tones: tones,
          title: 'Voice-Time Sync Calibration',
          trailing: TextButton(onPressed: () => ctrl.setSyncOffsetMs(0), child: const Text('Reset 0 ms')),
          children: [
            const Text('Anchors animations & karaoke captions to hardware AudioTrack.getTimestamp(). Adjust if Bluetooth earbuds add extra delay.'),
            const SizedBox(height: 8),
            Row(
              children: [
                const Text('Bluetooth / DAC Offset', style: TextStyle(fontWeight: FontWeight.w600)),
                const Spacer(),
                Text('${ctrl.settings.syncOffsetMs} ms', style: const TextStyle(fontFamily: 'monospace', fontWeight: FontWeight.w700)),
              ],
            ),
            Slider(
              min: -300,
              max: 300,
              divisions: 60,
              value: ctrl.settings.syncOffsetMs.toDouble().clamp(-300, 300),
              onChanged: (v) => ctrl.setSyncOffsetMs(v.round()),
            ),
            Text(
              'Pipeline latency: ${snap.audioLatencyMs} ms · Clock: ${snap.hwTimestampSynced ? "Hardware AudioTimestamp" : "Head Fallback"}',
              style: const TextStyle(fontFamily: 'monospace', fontSize: 12),
            ),
          ],
        ),

        // 3. Stage Theme & Power Preferences
        _SettingsCard(
          tones: tones,
          title: 'Stage Visuals & Preferences',
          children: [
            Wrap(
              spacing: 8,
              runSpacing: 8,
              children: [
                for (final p in StagePalette.all.values)
                  ChoiceChip(
                    selected: p.id == ctrl.settings.stageTheme,
                    label: Text(p.name),
                    onSelected: (_) => ctrl.setStageTheme(p.id),
                  ),
              ],
            ),
            const SizedBox(height: 8),
            SwitchListTile(contentPadding: EdgeInsets.zero, title: const Text('Live Karaoke Stage Captions'), value: ctrl.settings.captionsEnabled, onChanged: (v) => ctrl.updateSettings((s) => s.captionsEnabled = v)),
            SwitchListTile(contentPadding: EdgeInsets.zero, title: const Text('Auto-Advance to Next Scene'), value: ctrl.settings.autoAdvance, onChanged: (v) => ctrl.updateSettings((s) => s.autoAdvance = v)),
            SwitchListTile(contentPadding: EdgeInsets.zero, title: const Text('Auto Picture-in-Picture on Home'), value: ctrl.settings.autoPip, onChanged: (v) => ctrl.updateSettings((s) => s.autoPip = v)),
            SwitchListTile(contentPadding: EdgeInsets.zero, title: const Text('Haptic Ticks on Scrub & Quiz'), value: ctrl.settings.hapticsEnabled, onChanged: (v) => ctrl.updateSettings((s) => s.hapticsEnabled = v)),
          ],
        ),

        // 4. AI .tmd Prompt, Cache & Offline Backup
        _SettingsCard(
          tones: tones,
          title: 'AI .tmd Engine, Cache & Backup',
          children: [
            Wrap(
              spacing: 8,
              runSpacing: 8,
              children: [
                FilledButton.tonal(
                  onPressed: () {
                    Clipboard.setData(const ClipboardData(text: TmdCompiler.aiAuthoringPrompt));
                    ScaffoldMessenger.of(context).showSnackBar(const SnackBar(content: Text('AI .tmd authoring prompt copied to clipboard')));
                  },
                  child: const Text('Copy AI .tmd Prompt'),
                ),
                OutlinedButton(
                  onPressed: () {
                    Clipboard.setData(ClipboardData(text: ctrl.exportBackupJson()));
                    ScaffoldMessenger.of(context).showSnackBar(const SnackBar(content: Text('Offline backup JSON copied to clipboard')));
                  },
                  child: const Text('Copy Backup JSON'),
                ),
                OutlinedButton(
                  onPressed: () async {
                    await ctrl.voice.clearAudioCache();
                    await ctrl.refreshNativeTelemetry();
                    if (context.mounted) ScaffoldMessenger.of(context).showSnackBar(const SnackBar(content: Text('PCM audio cache cleared')));
                  },
                  child: const Text('Clear PCM Cache'),
                ),
              ],
            ),
          ],
        ),

        // 5. Live Hardware & Rust FFI Diagnostics
        _SettingsCard(
          tones: tones,
          title: 'Live Rust FFI & Hardware Diagnostics',
          trailing: TextButton(onPressed: ctrl.refreshNativeTelemetry, child: const Text('Refresh')),
          children: [
            _DiagRow('Rust Core FFI', rustInfo['nativeLoaded'] == true ? 'Active (${rustInfo['version']})' : 'Dart Fallback'),
            _DiagRow('Voice Backend', '${snap.backend} (${snap.isBundledModel ? "Bundled" : "User"})'),
            _DiagRow('Native Heap', '${snap.nativeHeapMb} MB'),
            _DiagRow('Device RAM', '${ctrl.diagnostics['availRamMb'] ?? 0} / ${ctrl.diagnostics['totalRamMb'] ?? 0} MB'),
            _DiagRow('PCM Disk Cache', '${snap.cacheDiskMb.toStringAsFixed(2)} MB (${snap.cacheHits} hits / ${snap.cacheMisses} misses)'),
          ],
        ),
      ],
    );
  }
}

class _SettingsCard extends StatelessWidget {
  final ArtefactTones tones;
  final String title;
  final Widget? trailing;
  final List<Widget> children;
  const _SettingsCard({required this.tones, required this.title, this.trailing, required this.children});

  @override
  Widget build(BuildContext context) {
    return Container(
      margin: const EdgeInsets.only(bottom: 14),
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(color: tones.surface, borderRadius: BorderRadius.circular(14), border: Border.all(color: tones.border)),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Expanded(child: Text(title, style: const TextStyle(fontWeight: FontWeight.w800, fontSize: 14.5))),
              if (trailing != null) trailing!,
            ],
          ),
          const SizedBox(height: 10),
          ...children,
        ],
      ),
    );
  }
}

class _DiagRow extends StatelessWidget {
  final String k;
  final String v;
  const _DiagRow(this.k, this.v);

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 3),
      child: Row(
        children: [
          Text(k, style: Theme.of(context).textTheme.bodySmall),
          const Spacer(),
          Text(v, style: const TextStyle(fontFamily: 'monospace', fontSize: 12, fontWeight: FontWeight.w600)),
        ],
      ),
    );
  }
}
