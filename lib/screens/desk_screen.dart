import 'package:file_picker/file_picker.dart';
import 'package:flutter/material.dart';
import '../engine/tmd_compiler.dart';
import '../state/tutor_controller.dart';
import '../theme/artefact_theme.dart';

class DeskScreen extends StatelessWidget {
  final TutorController ctrl;
  const DeskScreen({super.key, required this.ctrl});

  Future<void> _pickCourse(BuildContext context) async {
    final res = await FilePicker.platform.pickFiles(type: FileType.any);
    final path = res?.files.single.path;
    if (path == null) return;
    final err = await ctrl.importCourseFile(path);
    if (context.mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text(err == null ? 'Course imported offline' : err)),
      );
    }
  }

  Future<void> _openPasteDialog(BuildContext context) async {
    final nameCtrl = TextEditingController(text: 'dsa_demo.tmd');
    final bodyCtrl = TextEditingController();
    await showDialog<void>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('Quick Paste AI .tmd Course'),
        content: SizedBox(
          width: 520,
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              TextField(controller: nameCtrl, decoration: const InputDecoration(labelText: 'Filename (.tmd)', border: OutlineInputBorder())),
              const SizedBox(height: 10),
              TextField(
                controller: bodyCtrl,
                maxLines: 9,
                style: const TextStyle(fontFamily: 'monospace', fontSize: 12.5),
                decoration: const InputDecoration(hintText: 'Paste AI-generated .tmd Markdown here…', border: OutlineInputBorder()),
              ),
            ],
          ),
        ),
        actions: [
          TextButton(
            onPressed: () {
              nameCtrl.text = 'dsa_memory_demo.tmd';
              bodyCtrl.text = TmdCompiler.builtInSampleTmd;
            },
            child: const Text('Load Built-in Demo'),
          ),
          TextButton(onPressed: () => Navigator.pop(ctx), child: const Text('Cancel')),
          FilledButton(
            onPressed: () async {
              if (bodyCtrl.text.trim().length < 20) return;
              Navigator.pop(ctx);
              final err = await ctrl.importPastedTmd(nameCtrl.text.trim(), bodyCtrl.text);
              if (context.mounted) {
                ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(err ?? 'Saved streaming .tmd course')));
              }
            },
            child: const Text('Save & Open'),
          ),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final tones = ArtefactTones.of(context);
    final due = ctrl.dueSm2Cards.length;

    return ListView(
      padding: const EdgeInsets.fromLTRB(16, 16, 16, 28),
      children: [
        Wrap(
          alignment: WrapAlignment.spaceBetween,
          crossAxisAlignment: WrapCrossAlignment.end,
          spacing: 12,
          runSpacing: 10,
          children: [
            Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text('Study Desk', style: Theme.of(context).textTheme.headlineSmall?.copyWith(fontWeight: FontWeight.w800)),
                const SizedBox(height: 2),
                Text('100% offline · Streams .tmd, .tdeck.zip & .tutorpack.zip', style: Theme.of(context).textTheme.bodySmall),
              ],
            ),
            Wrap(
              spacing: 8,
              children: [
                OutlinedButton(onPressed: () => _openPasteDialog(context), child: const Text('+ Paste AI .tmd')),
                FilledButton(onPressed: () => _pickCourse(context), child: const Text('+ Import File')),
              ],
            ),
          ],
        ),
        const SizedBox(height: 14),
        Wrap(
          spacing: 8,
          runSpacing: 8,
          children: [
            _StatChip(label: 'Courses', value: '${ctrl.catalog.length}', bg: tones.surface, border: tones.border),
            _StatChip(label: 'Streak', value: '${ctrl.sm2StreakDays}d', bg: tones.butterBg, border: tones.butterBorder),
            _StatChip(label: 'Due Review', value: '$due', bg: tones.skyBg, border: tones.skyBorder),
            _StatChip(label: 'Core', value: ctrl.rust.isNativeLoaded ? 'Rust FFI' : 'Dart Fallback', bg: tones.sageBg, border: tones.sageBorder),
          ],
        ),
        const SizedBox(height: 16),
        if (ctrl.catalog.isEmpty)
          Container(
            padding: const EdgeInsets.all(28),
            decoration: BoxDecoration(
              color: tones.paperBg,
              borderRadius: BorderRadius.circular(16),
              border: Border.all(color: tones.paperBorder),
            ),
            child: Column(
              children: [
                Icon(Icons.play_lesson_outlined, size: 48, color: Theme.of(context).colorScheme.primary),
                const SizedBox(height: 12),
                Text('Your Offline Study Desk is Ready', style: Theme.of(context).textTheme.titleMedium?.copyWith(fontWeight: FontWeight.w800)),
                const SizedBox(height: 6),
                const Text(
                  'Import any .tmd Markdown course or legacy .tutorpack.zip archive, or try the built-in DSA demo immediately.',
                  textAlign: TextAlign.center,
                ),
                const SizedBox(height: 16),
                Wrap(
                  spacing: 10,
                  runSpacing: 10,
                  alignment: WrapAlignment.center,
                  children: [
                    FilledButton(onPressed: () => _pickCourse(context), child: const Text('+ Import Course File')),
                    OutlinedButton(onPressed: () => _openPasteDialog(context), child: const Text('Paste / Demo .tmd')),
                  ],
                ),
              ],
            ),
          )
        else
          LayoutBuilder(
            builder: (context, cons) {
              final cols = cons.maxWidth >= 860 ? 3 : (cons.maxWidth >= 560 ? 2 : 1);
              return GridView.builder(
                shrinkWrap: true,
                physics: const NeverScrollableScrollPhysics(),
                itemCount: ctrl.catalog.length,
                gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
                  crossAxisCount: cols,
                  mainAxisExtent: 196,
                  crossAxisSpacing: 12,
                  mainAxisSpacing: 12,
                ),
                itemBuilder: (context, i) {
                  final c = ctrl.catalog[i];
                  final isTmd = c.format == 'tmd';
                  return InkWell(
                    borderRadius: BorderRadius.circular(14),
                    onTap: () => ctrl.openCourse(c.packId, focusPlayer: true),
                    child: Container(
                      padding: const EdgeInsets.all(14),
                      decoration: BoxDecoration(
                        color: tones.surface,
                        borderRadius: BorderRadius.circular(14),
                        border: Border.all(color: tones.border),
                      ),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Row(
                            children: [
                              Container(
                                padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
                                decoration: BoxDecoration(
                                  color: isTmd ? tones.lavenderBg : tones.skyBg,
                                  borderRadius: BorderRadius.circular(6),
                                  border: Border.all(color: isTmd ? tones.lavenderBorder : tones.skyBorder),
                                ),
                                child: Text(
                                  isTmd ? 'TMD STREAM' : c.subject.toUpperCase(),
                                  style: const TextStyle(fontSize: 10.5, fontWeight: FontWeight.w800),
                                ),
                              ),
                              const Spacer(),
                              IconButton(
                                visualDensity: VisualDensity.compact,
                                icon: Icon(c.starred ? Icons.star : Icons.star_border, size: 19, color: c.starred ? Colors.amber[700] : null),
                                onPressed: () => ctrl.toggleStar(c.packId),
                              ),
                              IconButton(
                                visualDensity: VisualDensity.compact,
                                icon: const Icon(Icons.close, size: 18),
                                onPressed: () => ctrl.deleteCourse(c.packId),
                              ),
                            ],
                          ),
                          const SizedBox(height: 6),
                          Text(c.title, maxLines: 2, overflow: TextOverflow.ellipsis, style: const TextStyle(fontWeight: FontWeight.w700, fontSize: 15)),
                          const SizedBox(height: 4),
                          Text(c.subtitle.isNotEmpty ? c.subtitle : c.author, maxLines: 1, overflow: TextOverflow.ellipsis, style: Theme.of(context).textTheme.bodySmall),
                          const Spacer(),
                          Row(
                            children: [
                              Text('${c.lessonCount} lessons · ${c.sizeMb >= 1 ? "${c.sizeMb.toStringAsFixed(1)} MB" : "${c.sizeKb.toStringAsFixed(0)} KB"}', style: Theme.of(context).textTheme.bodySmall),
                              const Spacer(),
                              FilledButton.tonal(
                                onPressed: () => ctrl.openCourse(c.packId, focusPlayer: true),
                                child: const Text('Open'),
                              ),
                            ],
                          ),
                        ],
                      ),
                    ),
                  );
                },
              );
            },
          ),
      ],
    );
  }
}

class _StatChip extends StatelessWidget {
  final String label;
  final String value;
  final Color bg;
  final Color border;
  const _StatChip({required this.label, required this.value, required this.bg, required this.border});

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 5),
      decoration: BoxDecoration(color: bg, borderRadius: BorderRadius.circular(999), border: Border.all(color: border)),
      child: Text('$label: $value', style: const TextStyle(fontSize: 12, fontWeight: FontWeight.w600)),
    );
  }
}
