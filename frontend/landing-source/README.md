# Landing page sources (Sprint LA, Decision 159)

These are the raw sources for the landing page's film and stills. They sit outside `public/`, so none of them goes into the build. The finished, compressed files are in `frontend/public/landing/`, and the page's words are in `src/pages/landing/copy.js`.

| Path | What it is | In git |
|---|---|---|
| `screens/` | Captures of the platform: the live site, the Warm look, light, 1280 px wide. Taken on the demo account "Demo Debby", which is Muiyuro's own account used with his permission (a recorded deviation from Decision 159). | yes |
| `demo-inputs/` | The invented CV (`demo-cv.md`, `.docx`) and the job advert used for CV coaching and interview practice | yes |
| `build_frames.py` | Builds each shot's start and end frames from `screens/`. Run it with `python build_frames.py`. | yes |
| `make_screens.py` | Crops four of the captures in `screens/` to their content column (no sidebar, no account name) and writes them as AVIF and WebP into `public/landing/` (`screen-*-750`), the real screens laid over the page's drawings (Sprint LC). Run it with `python make_screens.py`. | yes |
| `frames/` | Its output: 1280×720 PNGs | no (rebuilt) |
| `jobs.json`, `GENERATION-BRIEF.md` | The Higgsfield jobs and the brief Claude Cowork runs them from | yes |
| `generated/` | Higgsfield's raw outputs | no (large) |

## The film: shot list

The film is 50 s long, silent, in four chapters. Each screen shot starts on the whole screen as a window on sand, then pushes in slowly to the part that matters. Higgsfield animates between two real frames, and the last tenths of a second cross-fade into the real end frame. Each caption sits in the lower third and stays up across the shots listed with it.

| # | Shot | Starts from (real screen) | Camera | Caption (`DEMO_CAPTIONS`) |
|---|---|---|---|---|
| 0 | i01-opening | Illustration: a student at a desk in the evening | Slow drift right, steam, jacaranda sways | Not sure what you want yet? |
| **Direction** | | | | |
| 1 | s01-matatu | Interest check, question 7: "Service a matatu's engine at a garage" | Push-in to the question and its answers | Short questions about kinds of work, written for students in Kenya. |
| 2 | s02-written | Question 17, written for this student: "Built on: fintech and mobile money; data pipelines" | Push-in to "Built on" and the question | (same) |
| 3 | s03-sayback | "Here is what your answers say", Keep all, one line kept | Push-in to the heading and the first line | See what your answers say. Keep only what sounds like you. |
| **Careers** | | | | |
| 4 | s04-careers | Careers, For you: Big Data Developer, Computer Programmer, Machine Learning Engineer | Push-in to the tabs and the first rows | Careers close to what you told it. |
| 5 | s05-enter | The Big Data Developer panel: how people usually enter, through KUCCPS | Push-in to "How people usually enter" | What the work involves, and how people enter it in Kenya. |
| 6 | s06-beyond | Beyond our catalogue: Payments Platform Engineer, Data Pipeline Engineer | Push-in to the tab and the first rows | Directions beyond its own list, clearly marked. |
| **CV** | | | | |
| 7 | s07-cv-setup | CV coaching set up: the invented CV, the career and the job advert | Push-in to the two fields | Coach your CV against a real job description. |
| 8 | s08-cv-shows | "What your CV shows of each": three requirements Shown, each with the CV's own lines | Push-in to the Shown rows | See what is missing, and a project that would show it. |
| 9 | s09-cv-project | Project: "Scheduled pipeline for daily mobile-money totals with Airflow", built on the attachment work | Push-in to the title and "Builds on" | (same) |
| **Interview** | | | | |
| 10 | s10-question | Practice interview, question 1 of 6, for the invented advert | Push-in to the question | Practise the interview the way your field asks. |
| 11 | s11-feedback | Feedback: four points ticked with the words that covered them, one circle for the point to add | Push-in to the ticks and the circle | See which points you covered, and what a strong answer adds. |
| 12 | i02-endcard | Illustration: a sprout rising from a brush line | Locked camera; the sprout grows | TunzaCV. Career guidance for Kenyan university students. |

## Art direction

- **Medium.** Editorial gouache on warm paper, using the Warm look's sand tones: paper #faf8f4, sand #f2eee6 and #e6e0d4, warm brown-grey #5d5549.
- **The one colour.** The deep green #0b6b4f is the only colour, and it appears only on one small focal element: a young sprout. The interface keeps green for what can be pressed, so the drawings never use it for anything else.
- **People.** They are illustrative and stylised, with no likeness, no logos, no university crests or uniforms, and no readable text or screens.
- **Prompts.** The full prompts are in `jobs.json` → `style`.
