# scripts/

Checks that prove a behaviour by its effect, kept here so the evidence Chapter 5 cites can be produced again
(Decision 58, R9). Standard library only (Bash, Python 3); no dependency to install. Run from the repository root.
In Git Bash, any argument that starts with `/` is rewritten into a Windows path unless `MSYS_NO_PATHCONV=1` is set
(gotcha T35); the scripts set it themselves where they pass such paths.

| Script | What it proves | How to run it | Needs |
|---|---|---|---|
| `health-check.sh` | All seven services are up and answering | `bash scripts/health-check.sh` (`--no-wait` for one attempt) | The stack running |
| `measure-cv-review.py` | How long a CV review takes through the real endpoint, and that every quote it returns is in the CV (FR-05, NFR-02). Each line also lists the section labels and counts those that are not short labels (`labels_not_short`, always 0 against a current server, which drops them) and those not in normal capitals (`labels_odd_form`; Decision 59). Prints the marker its files carry | `CV_TOKEN=<token> python -I scripts/measure-cv-review.py --base http://localhost:<HTTP_PORT> [--career C001] [--repeat N] [short typical long hostile]` | The stack running; a signed-in student's token in `CV_TOKEN`, never on the command line or in a file |
| `measure-chat.py` | How long chat answers take through the real endpoint, on one machine (NFR-02; task 5.13 B1). Asks one warm-up and five questions, each in its own conversation, and prints the time and word count of each, then the median and slowest. `--answers FILE` keeps the text so two runs can be compared for the same kind of answer | `CHAT_TOKEN=<token> python -I scripts/measure-chat.py --base http://localhost:<HTTP_PORT> [--answers FILE]` | The stack running; a signed-in student's token in `CHAT_TOKEN`, never on the command line or in a file |
| `no-file-on-disk.sh` | An uploaded CV exists nowhere: the marker from `measure-cv-review.py` is on no file of the backend and in no table (G-b test 6) | `docker exec careerguidance-backend-1 touch /tmp/.cv-check-since`, then during and after a review: `bash scripts/no-file-on-disk.sh <marker> /tmp/.cv-check-since` | The stack running |
| `width-probe.py` | A screen fits a plain 375 px window (task 5.4 Stage 2; gotchas T34, T35): prints the width Chrome actually gave, refuses a reading if the screen's own text never appears or the width is wrong, and lists any element wider than the window. Can choose a file and press the submit button to measure a real result | `PROBE_TOKEN=<student token> python -I scripts/width-probe.py --base http://localhost:<HTTP_PORT> --path cv-review --expect "CV review" [--upload FILE --then-expect "Review of"] [--script JS] [--screenshot OUT.png]` (the path has no leading slash). Exit 0 fits, 1 overflows, 2 or 3 no reading | The stack running; Chrome (set `CHROME` if it is not at the usual path); a signed-in student's token in `PROBE_TOKEN`, never on the command line |

`fixtures/cv/` holds the made-up CVs (`short`, `typical`, `long`, and `hostile`, which ends with an instruction to the
reviewer). The people, schools and employers in them are invented or generic, and every address is under
`example.com`. Never add a real person's CV.
