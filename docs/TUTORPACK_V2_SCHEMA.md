# Tutorpack v2

A `.tutorpack` is a standard ZIP archive. The compressed archive is limited to
100 MiB, may contain at most 2,048 entries, and may expand to at most 200 MiB.
Archive names must be relative, unique paths; absolute paths, drive prefixes,
parent-directory components, symlinks, and special files are rejected. The app
keeps the ZIP intact and reads `manifest.json`, one lesson, or one asset on
demand.

## Archive layout

```text
manifest.json
lessons/L01.json
lessons/L02.json
assets/diagrams/orbit.svg
assets/audio/L01_S0.ogg
```

Only `manifest.json` and lesson entries are required. Assets are optional and
must be referenced by relative paths under `assets/`.

## Manifest

```json
{
  "schema_version": 2,
  "course_id": "orbital_mechanics",
  "title": "Orbital Mechanics",
  "subtitle": "A visual introduction",
  "author": "Course Author",
  "subject": "physics",
  "total_hours": 8,
  "default_stage_theme": "3b1b_slate",
  "preferred_voice": {
    "engine": "kokoro",
    "sid": 0,
    "speed": 1.0
  },
  "lessons": [
    {
      "index": 0,
      "id": "L01",
      "hour": 1,
      "hourTitle": "Gravity",
      "title": "The inverse-square law",
      "section": "1.1",
      "pages": "1-8",
      "duration": "12 min",
      "entry": "lessons/L01.json",
      "sceneCount": 2,
      "quizCount": 1
    }
  ]
}
```

`default_stage_theme` is `3b1b_slate` or `academic_white`. Use the slate theme
for v2 math, physics, and chemistry courses; legacy courses and unspecified
themes use academic white. `preferred_voice` is advisory and may contain
`engine`, non-negative `sid`, and `speed` in the inclusive range 0.5–2.0.
Lesson `entry` values must point to an existing `lessons/*.json` file. `index`
is zero-based and must match the lesson's position in the manifest; manifest
order defines session indices used by the app.

## Lesson and scene data

```json
{
  "formula": "F = G m_1 m_2 / r^2",
  "trap": "Doubling distance does not halve the force.",
  "notes": ["The force is attractive.", "The direction is radial."],
  "quizzes": [
    {
      "q": "What happens when distance doubles?",
      "opts": ["Force halves", "Force is quartered", "Force doubles"],
      "ans": 1,
      "exp": "The inverse-square law gives one quarter."
    }
  ],
  "lab_sliders": [],
  "scenes": [
    {
      "stamp": "00:00",
      "label": "Scaling",
      "heading": "A square-law relationship",
      "sub": "Track the force as separation changes.",
      "bullets": ["The curve falls rapidly with distance."],
      "segments": [
        {
          "bullet": 0,
          "stage": 1,
          "text": "First, compare the force at two different radii."
        }
      ],
      "timeline": [
        {
          "startSeg": 0,
          "endSeg": 0,
          "startFrac": 0,
          "endFrac": 1,
          "easing": "easeInOutCubic",
          "primitive": {
            "type": "curve",
            "expr": "1/(x^2)",
            "xMin": 0.5,
            "xMax": 4,
            "yMin": 0,
            "yMax": 4,
            "color": "#58C4DD",
            "drawProgress": 1
          }
        }
      ],
      "audio_ref": "assets/audio/L01_S0.ogg"
    }
  ]
}
```

Lesson objects may also include legacy course fields such as `id`, `hour`,
`hourTitle`, `title`, `section`, `pages`, `duration`, `visual`, and `diagramSpec`.
`segments[].text` is spoken and captioned text. `segments[].bullet` and
`segments[].stage` retain the legacy script/highlight behavior. `audio_ref` and
scene asset paths are relative to the pack root.

## Timeline tracks

Each scene's `timeline` is an ordered list of tracks. A track can have a
`primitive`, an `objects` array, or a `camera` object. `startSeg` and `endSeg`
are zero-based segment indices. The optional fractional bounds refine each
endpoint; defaults are `startFrac: 0` and `endFrac: 1`. Supported easing names
are `linear`, `easeInOutCubic`, `easeOutCubic`, `easeOutBack`, and `spring`.
Numeric `from`/`to` values and numeric arrays interpolate over the track's
progress. Camera values use `x`, `y`, and `zoom`:

```json
{
  "startSeg": 0,
  "endSeg": 2,
  "easing": "easeOutCubic",
  "camera": {
    "from": { "x": 0, "y": 0, "zoom": 1 },
    "to": { "x": 80, "y": -24, "zoom": 1.25 }
  }
}
```

Track progress is derived from the active caption segment and its TTS fraction,
so playback, pause, resume, and seeking stay aligned.

## Primitives

Coordinates are virtual-stage pixels on a 960 × 540 stage. Common fields are
`type`, `color`, `lineWidth`, `startSeg`, `endSeg`, and `easing`.

| `type` | Useful fields |
| --- | --- |
| `axes` | `x`, `y`, `width`, `height`, `ticks`, `xLabel`, `yLabel` |
| `polar_grid` | axes fields plus `rings`, `spokes` |
| `curve` | safe expression in `expr` or `yExpr`; optional `xExpr`, `xMin`, `xMax`, `yMin`, `yMax`, `samples`, `morphTo`, `morphProgress`, `area: {rectangles, baseline, color}`, and `tangent: {x, color}` |
| `vector` | `x`, `y`, `dx`, `dy`, `label`, `tipSize` |
| `vector_field` | safe expressions `u`, `v` over `x`, `y`, and `t`; `cols`, `rows`, `scale`; optional animated streamlines (`streamlines`, `streamlineCount`, `streamlineSteps`, `streamlineColor`) and `plot: {x,y,width,height}` |
| `geometry` | `shape` (`circle`, `ellipse`, `rect`, `polygon`, `line`, `arc`, `dot`), shape coordinates, optional `fill`, `rotation`, `glow`, `label` |
| `circle`, `ellipse`, `rect`, `polygon`, `line`, `arc`, `dot` | Geometry fields may be used directly as the primitive type |
| `brace`, `angle_mark` | `x`, `y`, `width`, `height`, `label`, `color` |
| `ring` | `x`, `y`, `radius`, `vertices`, `color` |
| `bond` | `x1`, `y1`, `x2`, `y2`, `bond` (`single`, `double`, `triple`, `wedge`, `dash`) |
| `atom_node` | `x`, `y`, `element` or `label`, `radius` |
| `electron_arrow` | `x`, `y`, `span`, `color` |
| `equation` | `x`, `y`, `fontSize`, `parts: [{text,color,kind,gap,numerator,denominator}]`, optional `box`, `boxColor` |
| `callout` | `x`, `y`, `width`, `height`, `text`, `targetX`, `targetY`, `color` |
| `asset_image` | `src` under `assets/`, `x`, `y`, `width`, `height` |

Curve expressions are parsed without JavaScript `eval`. They support `x`, `t`,
`pi`, `e`, parentheses, `+`, `-`, `*`, `/`, `^`, and the functions `sin`, `cos`,
`tan`, `sqrt`, `abs`, `exp`, and `log`. Keep expressions and labels short and
avoid embedding executable markup in asset paths.
