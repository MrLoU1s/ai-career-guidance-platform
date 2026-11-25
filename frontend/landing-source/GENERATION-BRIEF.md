# Generation brief: TunzaCV landing page film and stills

This brief is for Claude Cowork. Run it with the Higgsfield connector, under Higgsfield's 3-day unlimited trial. Claude Code wrote it in Sprint LA (Decision 159). After the run, Claude Code checks the outputs, cuts the film and converts the stills. You only generate and download.

**Before you start.** Give Cowork access to this folder:

    C:\Users\Muiyuro\Documents\Backend-Programming\Troll repository\frontend\landing-source

Every path below is relative to it. The jobs, with every prompt written out, are in `jobs.json`. The film's source frames are in `frames/`.

## Hard rules

1. **Spend no credits.** Use only the trial's unlimited generations.
   - Before the first job, call `models_explore` with `unlim: true`. Check that each configuration below is covered:
     - `seedance_2_5`: `omni_reference`, 5 s, 720p, audio off;
     - `nano_banana_2_1` at 2k.
   - If one is not covered, or a quote shows a credit cost above 0, stop and report it. Do not change the model, resolution or duration to make it fit. The account holds only about 10 credits.
2. **Publish nothing.**
   - Never call `publish_project`, `share_project`, `update_project_sharing`, `publish_website`, `create_website`, `deploy_website`, `participate_in_contest`, or any TikTok, Meta or feed tool.
   - Never call a billing, plan, trial or auto-renewal tool. Muiyuro handles those.
3. **Keep the film silent.** Every video job has `generate_audio: false`.
4. **Use image-to-video from the real frames only.** Every screen clip starts from `frames/<id>-start.png` and ends on `frames/<id>-end.png`. Never generate an interface from text. Never add an image reference other than the two frames.
5. **Upload local files with the documented sequence:**
   - call `media_upload`;
   - `curl -X PUT` the file to the URL it returns;
   - call `media_confirm`.
   
   Upload each frame once, and reuse its media id for both variants.
6. **Name the outputs exactly** as listed below, and download every one into `generated/`. Do not rename, crop, upscale, or re-encode anything.
7. **Stop after the round you were asked to run.**
   - Round 1 is the stills and the screen clips.
   - Round 2 (the two moving illustrations) runs only once `jobs.json` → `round_2.chosen` names the chosen stills. Claude Code fills that in after Muiyuro picks.
   - Retries run only for the ids listed in `jobs.json` → `retries.items`.

## Prompts

`jobs.json` holds three shared texts: `style`, `screen_motion` and the `{focus}` of each shot. Build each prompt by replacing `{style}`, `{screen_motion}` and `{focus}` with those texts, word for word. Add nothing to the prompts.

## Round 1

### Stills: 8 prompts × 2 = 16 images

Model `nano_banana_2_1`, `resolution: "2k"`, with the `aspect_ratio` given in `jobs.json` for each still. Two images per prompt. Save them as `generated/<id>-a.png` and `generated/<id>-b.png`.

| id | Use | Aspect |
|---|---|---|
| hero-wide | Hero on a wide screen | 16:9 |
| hero-tall | Hero on a phone | 4:5 |
| feature-direction | "Find your direction" | 4:3 |
| feature-careers | "Careers close to what you told it" | 4:3 |
| feature-cv | "A CV coached for the job you want" | 4:3 |
| feature-interview | "Interview practice with feedback" | 4:3 |
| og-base | Link preview background; Claude Code adds the title | 16:9 |
| endcard | The film's last frame | 16:9 |

### Screen clips: 11 shots × 2 = 22 clips

Settings for every clip:

| Setting | Value |
|---|---|
| Model | `seedance_2_5` |
| `mode` | `omni_reference` |
| `duration` | 5 |
| `resolution` | `720p` |
| `aspect_ratio` | `16:9` |
| `generate_audio` | false |
| `medias` | `start_image` = `frames/<id>-start.png`, `end_image` = `frames/<id>-end.png` |
| Prompt | `{screen_motion} {focus}` |

Make two clips per shot, and save them as `generated/<id>-a.mp4` and `generated/<id>-b.mp4`.

The ids are `s01-matatu`, `s02-written`, `s03-sayback`, `s04-careers`, `s05-enter`, `s06-beyond`, `s07-cv-setup`, `s08-cv-shows`, `s09-cv-project`, `s10-question` and `s11-feedback`.

### When round 1 is done

Write `generated/manifest.json`. It is one entry per output file, with these fields:

- `file`
- `job_id`
- `model`
- the parameters used
- the credits charged (expected 0)
- a one-line note on anything that looked wrong

For any clip that clearly failed, put the reason in the note, but do not retry it. Failures include a blank or garbled screen, a cut away, or text that visibly rewrites itself. Then stop, and tell Muiyuro that round 1 is in `generated/`.

## Round 2 and retries (later, when asked)

- **Round 2:**
  - `i01-opening` animates the chosen opening still, `i02-endcard` the chosen end card.
  - Each takes the still as `start_image` only, with the prompt written out in `jobs.json`, and the same video settings as above.
  - Make two of each, saved as `generated/<id>-a.mp4` and `-b.mp4`.
- **Retries:**
  - For each id in `retries.items`, run the same job again with two variants, saved as `-c` and `-d`.
  - The cap is one retry round per shot. If a shot still fails, Claude Code cuts it from the two real frames with ffmpeg instead, and does not generate again.
- Add the new files to `manifest.json`, then stop.

## How Claude Code checks a clip (for reference)

- It takes the last frame of each clip with ffmpeg and sets it beside `frames/<id>-end.png`. It also looks at a frame from the middle.
- A clip passes only if:
  - every word is the platform's own and readable at 720p;
  - nothing appears that is not in the frames;
  - the move is one smooth push-in.
- In the cut, the last few tenths of a second cross-fade into the real end frame. What a viewer reads on the final moment of each shot is therefore always the real screen.

## Run 2 (round 2 plus retries), 2026-11-25

`round_2.chosen` and `retries.items` are now filled in. In one run:

1. **Round 2:**
   - `i01-opening`: `start_image` = `generated/hero-wide-a.png`.
   - `i02-endcard`: `start_image` = `generated/endcard-b.png`.
   - Use the prompts in `jobs.json` and the same video settings as the screen clips, but with no `end_image`.
   - Make two of each, saved as `generated/<id>-a.mp4` and `-b.mp4`.
2. **Retries:**
   - `s05-enter` and `s11-feedback`: the same job as in round 1, with the same frames and prompt. Make two of each, saved as `-c.mp4` and `-d.mp4`.
   - `feature-cv`: use the new prompt in `retries.items`, with `{style}` replaced and the same model and settings as round 1. Make two, saved as `generated/feature-cv-c.png` and `-d.png`.

That is 8 video jobs and 2 image jobs. The hard rules still apply. Add every new file to `generated/manifest.json`, then stop.
