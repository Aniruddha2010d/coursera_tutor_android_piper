# Tutor Markdown Deck (`.tmd`) Specification & AI Prompt

**Tutor Markdown Deck (`.tmd`)** is a plain-text, zero-coordinate course format built specifically for **LLM authoring** and **O(1)-RAM multi-GB streaming** on mobile and desktop.

## Why `.tmd`?

1. **~70% Fewer Tokens:** Write clean Markdown + semantic blocks (`@memory`, `@array`, `@tree`, `@flow`, `@plot`, `@compare`, `@code`, `@quiz`) with zero hand-coded pixel coordinates or fragile JSON escaping.
2. **Instant Multi-GB Streaming:** `rust_core` indexes `## ` lesson boundaries in a single 64 KB pass (`lesson_id -> byte_offset, byte_length`). Opening a lesson seeks directly to its 5–40 KB slice.
3. **Backward Compatible:** Legacy `.tutorpack.zip` and `.tdeck.zip` archives continue to stream lazily alongside `.tmd`.

---

## Format Reference

### 1. Course Frontmatter (Top of File)
```yaml
---
course_id: dsa_systems_101
title: "DSA & Memory Systems"
subtitle: "Cache-Aware Data Structures in C & Python"
author: "Offline Tutor Studio"
subject: "cs"
total_hours: 2.5
theme: "3b1b_slate"   # 3b1b_slate | coursera_light | midnight_oled | blueprint_pro | warm_paper
---
```

### 2. Hierarchy & Lesson Directives
- `# Hour 1: Module Title` — Groups lessons into modules/hours.
- `## L01: Lesson Title` — Starts a lazily streamed lesson.
- `@duration 15 min` — Displayed in Desk & Syllabus.
- `@formula ...` — Renders the amber Key Formula card in Transcript.
- `@trap ...` — Renders the red Common Exam/Code Trap card in Transcript.
- `@note ...` — Appends study takeaway bullet.
- `@lab_title ...` — Title for the Lab tab.
- `@lab key=k label="PyObject bytes" min=16 max=64 step=4 default=36 unit="B"` — Creates an interactive slider bound directly to `@plot` math variables.
- `### Scene 1: Scene Heading | Visual` — Starts a scene (`Visual`, `Lab`, `Array`, `Tree`, `Compare`, `Code`, or `Quiz`).

### 3. Declarative Visual Blocks

| Block | Syntax | Auto-Layout Output |
| :--- | :--- | :--- |
| ````@memory` | `REGION: cell 1 \| cell 2 \| cell 3` (1–3 lines) | Side-by-side memory region cards |
| ````@array` | `values: 4, 8, 15`, `pointers: L=0, mid=1`, `highlight: 0..2`, `caption: ...` | Indexed contiguous array + window highlight + pointers |
| ````@tree` | `nodes: 10, 20, 15, 40, null, 30`, `highlight: 10, 15` | Balanced binary tree with highlighted path |
| ````@flow` | `Step 1 -> Step 2 -> Step 3 -> Step 4` | Connected horizontal pipeline boxes |
| ````@plot` | `x: 0..10`, `y: 0..500`, `eq: f(x)`, `curve: k * x \| #FF6B6B \| Label \| area` | Interactive AST curve plot + Riemann rectangles + touch probe |
| ````@compare` | `LEFT: Title` + bullets, `RIGHT: Title` + bullets | Two-column side-by-side comparison cards |
| ````@code c` | Optional `@highlight 2,4` + code lines | Dark monospace code card with highlighted lines |
| ````@quiz` | `Q: ...`, `- wrong`, `* correct`, `EXP: ...` | Interactive MCQ + SM-2+ flashcard rating |

### 4. Narration & Cadence
Any plain paragraph inside a scene becomes a spoken segment synced to the hardware audio clock. Use `[pause=350]` (60–2500 ms) for deliberate teaching beats.

---

## Copy-Paste Master Prompt for Any AI

> Generate a complete offline interactive course in **Tutor Markdown Deck (`.tmd`)** format on **[TOPIC]**:
> 1. Start with YAML frontmatter: `course_id`, `title`, `subtitle`, `author`, `subject`, `total_hours`, `theme: "3b1b_slate"`.
> 2. Organize into modules with `# Hour 1: Module Title` and lessons with `## L01: Lesson Title`.
> 3. Give every lesson `@duration`, `@formula`, `@trap`, `@note`, and (where math/scaling applies) `@lab_title` + `@lab key=... label="..." min=... max=... step=... default=... unit="..."`.
> 4. Break each lesson into 2–4 scenes using `### Scene N: Title | Visual` (or `Lab`, `Array`, `Tree`, `Compare`, `Code`).
> 5. Pair every scene with a declarative visual block (`@memory`, `@array`, `@tree`, `@flow`, `@plot`, `@compare`, or `@code <lang>`) using **zero pixel coordinates**.
> 6. Write clear, intuitive, 3Blue1Brown-style spoken narration paragraphs under each visual block, inserting `[pause=320]` at key conceptual turns.
> 7. End every lesson with 1–2 `@quiz` blocks (`Q:`, `- wrong`, `* correct`, `EXP:`).
> Output raw `.tmd` Markdown only.

See [samples/dsa_memory_demo.tmd](../samples/dsa_memory_demo.tmd) for a complete working example.
