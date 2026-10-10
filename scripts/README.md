# scripts/

Checks that prove a behaviour by its effect, kept here so the evidence Chapter 5 cites can be produced again
(Decision 58, R9). Standard library only (Bash, Python 3); no dependency to install. Run from the repository root.
In Git Bash, any argument that starts with `/` is rewritten into a Windows path unless `MSYS_NO_PATHCONV=1` is set
(gotcha T35); the scripts set it themselves where they pass such paths.

| Script | What it proves | How to run it | Needs |
|---|---|---|---|
| `health-check.sh` | All seven services are up and answering | `bash scripts/health-check.sh` (`--no-wait` for one attempt) | The stack running |
| `measure-cv-review.py` | How long a CV review takes through the real endpoint, and that every quote it returns is in the CV (FR-05, NFR-02). Prints the marker its files carry | `CV_TOKEN=<token> python -I scripts/measure-cv-review.py --base http://localhost:<HTTP_PORT> [--career C001] [--repeat N] [short typical long hostile]` | The stack running; a signed-in student's token in `CV_TOKEN`, never on the command line or in a file |
| `no-file-on-disk.sh` | An uploaded CV exists nowhere: the marker from `measure-cv-review.py` is on no file of the backend and in no table (G-b test 6) | `docker exec careerguidance-backend-1 touch /tmp/.cv-check-since`, then during and after a review: `bash scripts/no-file-on-disk.sh <marker> /tmp/.cv-check-since` | The stack running |

`fixtures/cv/` holds the made-up CVs (`short`, `typical`, `long`, and `hostile`, which ends with an instruction to the
reviewer). The people, schools and employers in them are invented or generic, and every address is under
`example.com`. Never add a real person's CV.
