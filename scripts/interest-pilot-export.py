"""Aggregate export of the anonymous Strathmore pilot of the interest check (Decision 89(i); task 5 of the Decision 89 build).

Reads the pilot table's answers and prints what Chapter 5 reports, and nothing about any one student: no row is printed, and a row
holds no user in any case (Decision 89(d)). Per scale, Cronbach's alpha with its 95% interval (Feldt's, from the F distribution),
to set against .74 to .81 in the Mini-IP's United States validation sample; the correlations of the six scales; how many task cards
were answered, and the share of students who stopped before the rule ever stops (so pressed Finish now); and the share of "Not sure"
for each card, a check of KeSCO-2022's wording for students. The order of the six scales against Holland's circular model is not
tested here: its method's source enters Paper_Index.md first (Decision 89(i)), so only the descriptive averages are printed. Time taken
is not in the table, by design (no time finer than the week is kept), and how often the cards changed the first five is not
computed here.

No dependency beyond the standard library. The input is CSV with a header "items,cards" on standard input or in the file named: the
30 answers of a student separated by spaces, in the order the check showed them, and the task-card answers as JSON by card identifier.
From the repository root, with the stack running (RUNBOOK.md, "The Strathmore pilot of the interest check"):

    docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance --csv \
      -c "SELECT array_to_string(item_answers, ' ') AS items, card_answers::text AS cards FROM interest_pilot_responses" \
      | python -I scripts/interest-pilot-export.py

The 30 items' types are read from datasets/interest-check/mini-ip.json (override with --items).
"""
import argparse
import csv
import json
import math
import statistics
import sys
from collections import defaultdict
from pathlib import Path

TYPES = 'RIASEC'
NAMES = {'R': 'Realistic', 'I': 'Investigative', 'A': 'Artistic', 'S': 'Social', 'E': 'Enterprising', 'C': 'Conventional'}
# The rule never stops the task cards before this many unless nothing in the first ten is left to ask (Decision 89(b))
MIN_BEFORE_STOP = 6
ENOUGH = 30  # Decision 89(i): below this an alpha near .75 has an interval too wide to say anything
REFERENCE = '.74 to .81'


# ---------------------------------------------------------------------------------------------------------------- the F distribution

def _beta_continued_fraction(a, b, x):
    tiny = 1e-300
    c, d = 1.0, 1.0 - (a + b) * x / (a + 1.0)
    d = 1.0 / (d if abs(d) > tiny else tiny)
    h = d
    for m in range(1, 400):
        for numerator in (m * (b - m) * x / ((a + 2 * m - 1) * (a + 2 * m)),
                          -(a + m) * (a + b + m) * x / ((a + 2 * m) * (a + 2 * m + 1))):
            d = 1.0 + numerator * d
            d = 1.0 / (d if abs(d) > tiny else tiny)
            c = 1.0 + numerator / c
            c = c if abs(c) > tiny else tiny
            h *= d * c
        if abs(d * c - 1.0) < 1e-14:
            break
    return h


def regularised_beta(a, b, x):
    """I_x(a, b), the regularised incomplete beta function."""
    if x <= 0:
        return 0.0
    if x >= 1:
        return 1.0
    front = math.exp(math.lgamma(a + b) - math.lgamma(a) - math.lgamma(b) + a * math.log(x) + b * math.log(1 - x))
    if x < (a + 1) / (a + b + 2):
        return front * _beta_continued_fraction(a, b, x) / a
    return 1.0 - front * _beta_continued_fraction(b, a, 1 - x) / b


def f_cdf(x, d1, d2):
    return regularised_beta(d1 / 2, d2 / 2, d1 * x / (d1 * x + d2)) if x > 0 else 0.0


def f_quantile(p, d1, d2):
    low, high = 0.0, 1.0
    while f_cdf(high, d1, d2) < p:
        high *= 2
    for _ in range(200):
        middle = (low + high) / 2
        if f_cdf(middle, d1, d2) < p:
            low = middle
        else:
            high = middle
    return (low + high) / 2


# ---------------------------------------------------------------------------------------------------------------- the measures

def cronbach_alpha(columns):
    """Alpha of k items answered by n students (columns: k lists of n answers), or None if the scale has no variance."""
    k, n = len(columns), len(columns[0])
    totals = [sum(column[i] for column in columns) for i in range(n)]
    total_variance = statistics.variance(totals)
    if total_variance == 0:
        return None
    return k / (k - 1) * (1 - sum(statistics.variance(column) for column in columns) / total_variance)


def feldt_interval(alpha, n, k, level=0.95):
    """Feldt's confidence interval for alpha: (1 - alpha_hat) / (1 - alpha) follows F with n-1 and (n-1)(k-1) degrees of freedom."""
    d1, d2 = n - 1, (n - 1) * (k - 1)
    tail = (1 - level) / 2
    return 1 - (1 - alpha) * f_quantile(1 - tail, d1, d2), 1 - (1 - alpha) * f_quantile(tail, d1, d2)


def pearson(x, y):
    mean_x, mean_y = statistics.fmean(x), statistics.fmean(y)
    covariance = sum((a - mean_x) * (b - mean_y) for a, b in zip(x, y))
    spread = math.sqrt(sum((a - mean_x) ** 2 for a in x) * sum((b - mean_y) ** 2 for b in y))
    return covariance / spread if spread else None


# ---------------------------------------------------------------------------------------------------------------- reading

def item_types(path):
    items = sorted(json.loads(Path(path).read_text(encoding='utf-8'))['items'], key=lambda item: item['position'])
    if [item['position'] for item in items] != list(range(1, 31)):
        sys.exit('%s: the items are not positions 1 to 30' % path)
    return [item['type'] for item in items]


def read_rows(handle):
    students = []
    for number, row in enumerate(csv.DictReader(handle), start=2):
        try:
            answers = [int(a) for a in row['items'].split()]
            cards = json.loads(row['cards'])
        except (KeyError, ValueError) as error:
            sys.exit('line %d is not "items,cards" (%s)' % (number, error))
        if len(answers) != 30 or any(a < 0 or a > 4 for a in answers):
            sys.exit('line %d: expected 30 answers from 0 to 4' % number)
        students.append((answers, cards))
    return students


# ---------------------------------------------------------------------------------------------------------------- the report

def report(students, types):
    n = len(students)
    print('Strathmore pilot of the interest check: %d students' % n)
    if n < ENOUGH:
        print('  %d is below the %d that Decision 89(i) asks for: at 8 to 15 an alpha near .75 has an interval of about .48 to .90, too wide '
              'to say anything. Treat everything below as a check that the export works.' % (n, ENOUGH))
    if n < 3:
        return

    print('\nCronbach\'s alpha per scale, with Feldt\'s 95%% interval (the Mini-IP\'s United States validation sample: %s)' % REFERENCE)
    sums = {}
    for t in TYPES:
        positions = [i for i, kind in enumerate(types) if kind == t]
        columns = [[answers[i] for answers, _ in students] for i in positions]
        sums[t] = [sum(column[s] for column in columns) for s in range(n)]
        alpha = cronbach_alpha(columns)
        if alpha is None:
            print('  %s  %-13s  no variance in the totals' % (t, NAMES[t]))
        else:
            low, high = feldt_interval(alpha, n, len(positions))
            print('  %s  %-13s  alpha %.2f  95%% interval %.2f to %.2f' % (t, NAMES[t], alpha, low, high))

    print('\nCorrelations of the six scale totals (Pearson), in the order R I A S E C')
    print('       ' + ''.join('%7s' % t for t in TYPES))
    matrix = {}
    for a in TYPES:
        cells = []
        for b in TYPES:
            r = 1.0 if a == b else pearson(sums[a], sums[b])
            matrix[a, b] = r
            cells.append('   n/a  ' if r is None else '%7.2f' % r)
        print('  %s  ' % a + ''.join(cells))
    # Holland's hexagon: neighbours (one step round it), then two steps, then opposite. Descriptive only.
    by_distance = defaultdict(list)
    for i, a in enumerate(TYPES):
        for j in range(i + 1, 6):
            if matrix[a, TYPES[j]] is not None:
                by_distance[min(j - i, 6 - (j - i))].append(matrix[a, TYPES[j]])
    print('  mean correlation of types one step apart %s, two steps apart %s, opposite %s (descriptive: the order test awaits its source in '
          'Paper_Index.md)' % tuple('%.2f' % statistics.fmean(by_distance[d]) if by_distance[d] else 'n/a' for d in (1, 2, 3)))

    print('\nTask cards')
    asked = [len(cards) for _, cards in students]
    early = sum(1 for count in asked if count < MIN_BEFORE_STOP)
    print('  answered per student: mean %.1f, from %d to %d' % (statistics.fmean(asked), min(asked), max(asked)))
    print('  fewer than %d answered: %d of %d (%.0f%%); the rule stops sooner only when nothing in the first ten is left to ask, so at '
          'least this share pressed Finish now' % (MIN_BEFORE_STOP, early, n, 100 * early / n))
    per_card = defaultdict(lambda: [0, 0])
    for _, cards in students:
        for card, answer in cards.items():
            per_card[card][0] += 1
            per_card[card][1] += answer == 0
    print('  "Not sure" rate of each card (the card, students asked, share Not sure), highest first:')
    for card, (count, unsure) in sorted(per_card.items(), key=lambda item: (-item[1][1] / item[1][0], item[0])):
        print('    %-8s asked %3d  Not sure %3.0f%%' % (card, count, 100 * unsure / count))
    print('\nNot in the table, by design or computed elsewhere: time taken; how often the cards changed the first five.')


def main():
    parser = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    parser.add_argument('file', nargs='?', help='the CSV (default: standard input)')
    parser.add_argument('--items', default=str(Path(__file__).resolve().parent.parent / 'datasets' / 'interest-check' / 'mini-ip.json'))
    args = parser.parse_args()
    types = item_types(args.items)
    if args.file:
        with open(args.file, newline='', encoding='utf-8') as handle:
            students = read_rows(handle)
    else:
        students = read_rows(sys.stdin)
    if not students:
        sys.exit('no rows: the pilot table is empty (or the setting was never on)')
    report(students, types)


if __name__ == '__main__':
    main()
