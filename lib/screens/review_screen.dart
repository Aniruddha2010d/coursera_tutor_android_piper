import 'package:flutter/material.dart';
import '../state/tutor_controller.dart';
import '../theme/artefact_theme.dart';

class ReviewScreen extends StatelessWidget {
  final TutorController ctrl;
  const ReviewScreen({super.key, required this.ctrl});

  Future<void> _pickExamDate(BuildContext context) async {
    final now = DateTime.now();
    final picked = await showDatePicker(
      context: context,
      initialDate: DateTime.tryParse(ctrl.settings.examDate) ?? now.add(const Duration(days: 90)),
      firstDate: now,
      lastDate: DateTime(2035),
    );
    if (picked != null) {
      ctrl.updateSettings((s) => s.examDate = picked.toIso8601String().split('T').first);
    }
  }

  @override
  Widget build(BuildContext context) {
    final tones = ArtefactTones.of(context);
    final due = ctrl.dueSm2Cards;
    String examLabel = 'Set Exam Date';
    if (ctrl.settings.examDate.isNotEmpty) {
      final dt = DateTime.tryParse(ctrl.settings.examDate);
      if (dt != null) {
        final days = dt.difference(DateTime.now()).inDays;
        examLabel = days >= 0 ? '$days days left' : 'Exam passed';
      }
    }

    return ListView(
      padding: const EdgeInsets.all(16),
      children: [
        Row(
          children: [
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text('Review & Retention', style: Theme.of(context).textTheme.headlineSmall?.copyWith(fontWeight: FontWeight.w800)),
                  const Text('Offline SM-2+ spaced repetition across all courses'),
                ],
              ),
            ),
            OutlinedButton.icon(
              onPressed: () => _pickExamDate(context),
              icon: const Icon(Icons.event, size: 17),
              label: Text(examLabel),
            ),
          ],
        ),
        const SizedBox(height: 16),
        Wrap(
          spacing: 10,
          runSpacing: 10,
          children: [
            _MetricTile('Due Today', '${due.length}', tones.skyBg, tones.skyBorder),
            _MetricTile('Mastery', '${ctrl.sm2MasteryPercent}%', tones.sageBg, tones.sageBorder),
            _MetricTile('Streak', '${ctrl.sm2StreakDays}d', tones.butterBg, tones.butterBorder),
            _MetricTile('Cards', '${ctrl.sm2Cards.length}', tones.lavenderBg, tones.lavenderBorder),
          ],
        ),
        const SizedBox(height: 18),
        if (due.isEmpty)
          Container(
            padding: const EdgeInsets.all(24),
            decoration: BoxDecoration(color: tones.paperBg, borderRadius: BorderRadius.circular(14), border: Border.all(color: tones.paperBorder)),
            child: const Text('All caught up! Answer Quiz checks inside any lesson to populate your SM-2+ review queue.', textAlign: TextAlign.center),
          )
        else
          for (final c in due.take(30))
            Container(
              margin: const EdgeInsets.only(bottom: 10),
              padding: const EdgeInsets.all(12),
              decoration: BoxDecoration(color: tones.surface, borderRadius: BorderRadius.circular(12), border: Border.all(color: tones.border)),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text('${c.lessonId} · ${c.preview}', style: const TextStyle(fontWeight: FontWeight.w700)),
                  const SizedBox(height: 4),
                  Text('Ease ${c.ease.toStringAsFixed(2)} · Lapses ${c.lapses}', style: Theme.of(context).textTheme.bodySmall),
                  const SizedBox(height: 8),
                  Wrap(
                    spacing: 8,
                    children: [
                      for (final r in const [('Again', 1), ('Hard', 3), ('Good', 4), ('Easy', 5)])
                        ActionChip(
                          label: Text(r.$1),
                          onPressed: () {
                            final d = ctrl.reviewSm2(c.cardId, c.courseId, c.lessonId, r.$2);
                            ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text('Next review +${d}d')));
                          },
                        ),
                    ],
                  ),
                ],
              ),
            ),
      ],
    );
  }
}

class _MetricTile extends StatelessWidget {
  final String label;
  final String value;
  final Color bg;
  final Color border;
  const _MetricTile(this.label, this.value, this.bg, this.border);

  @override
  Widget build(BuildContext context) {
    return Container(
      width: 148,
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(color: bg, borderRadius: BorderRadius.circular(12), border: Border.all(color: border)),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(value, style: const TextStyle(fontSize: 22, fontWeight: FontWeight.w800)),
          Text(label.toUpperCase(), style: const TextStyle(fontSize: 11, fontWeight: FontWeight.w700)),
        ],
      ),
    );
  }
}
