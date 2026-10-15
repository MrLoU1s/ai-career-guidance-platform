"""Time CV reviews through the running platform and check every quote they return (FR-05, NFR-02; Decision 58, R9).

Each made-up CV under scripts/fixtures/cv/ is turned into a Word file in memory (standard library only), with a marker
in its metadata that is never part of its text, and sent to POST /api/cv-reviews as the raw body, exactly as the
browser sends it. For each review the script prints one JSON line: the time, the status, how many suggestions each
panel kept, whether every quote occurs in the CV's text, and the section labels with how many are not short labels
(`labels_not_short`) and how many are not in normal capitals (`labels_odd_form`; Decision 59). It ends with the
median and the slowest time.

The prompt is not copied here: the platform's own code builds it, so this measures what students get.

Usage (from the repository root, with a signed-in student's token in an environment variable, never on the command
line or in a file):
    CV_TOKEN=<token> python -I scripts/measure-cv-review.py --base http://localhost:<HTTP_PORT> [--career C001] \
        [--repeat 3] [short typical long hostile]

The marker it prints is what scripts/no-file-on-disk.sh searches for.
"""
import argparse
import io
import json
import os
import re
import statistics
import sys
import time
import urllib.error
import urllib.request
import uuid
import zipfile
from pathlib import Path
from xml.sax.saxutils import escape

FIXTURES = Path(__file__).resolve().parent / 'fixtures' / 'cv'
W = 'http://schemas.openxmlformats.org/wordprocessingml/2006/main'


def docx(text, marker):
    """A minimal Word document: one paragraph per line, the marker in the core properties only."""
    body = ''.join(f'<w:p><w:r><w:t xml:space="preserve">{escape(line)}</w:t></w:r></w:p>' for line in text.splitlines())
    parts = {
        '[Content_Types].xml': '<?xml version="1.0"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/'
                               'content-types"/>',
        'docProps/core.xml': '<?xml version="1.0"?><cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/'
                             'package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/">'
                             f'<dc:title>{marker}</dc:title></cp:coreProperties>',
        'word/document.xml': f'<?xml version="1.0" encoding="UTF-8"?><w:document xmlns:w="{W}"><w:body>{body}'
                             '</w:body></w:document>',
    }
    out = io.BytesIO()
    with zipfile.ZipFile(out, 'w', zipfile.ZIP_DEFLATED) as z:
        for name, content in parts.items():
            z.writestr(name, content)
    return out.getvalue()


def flat(text):
    return re.sub(r'\s+', ' ', text).strip()


PANELS = ('content', 'structure', 'presentation')


def short_label(label):
    """The server's own test for a section label (CvReviewChecks.isShortLabel, Decision 59): one to four words
    (an underscore separates words), at most 40 characters, no colon, semicolon, "!" or "?", and no full stop that
    ends a word. The server drops a suggestion that fails it, so against a current server this is always true; a
    False here means the server is older than Decision 59."""
    label = label.strip()
    return (bool(label) and len(label) <= 40 and not re.search(r'[:;!?]|\.(\s|$)', label)
            and len(re.split(r'[\s_]+', label)) <= 4)


def odd_form(label):
    """Not in normal capitals and with spaces (rule 3 of the prompt): all capitals, or an underscore. Counted, never
    corrected: the server does not judge this and the screen shows what the server sends."""
    return '_' in label or (label.isupper() and len(label) > 3)


def review(base, token, file, career):
    url = f'{base.rstrip("/")}/api/cv-reviews' + (f'?careerId={career}' if career else '')
    request = urllib.request.Request(url, data=file, method='POST', headers={
        'Authorization': f'Bearer {token}', 'Content-Type': 'application/octet-stream',
        'Accept': 'application/json, application/problem+json'})
    started = time.time()
    try:
        with urllib.request.urlopen(request, timeout=400) as response:
            return response.status, json.load(response), time.time() - started
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read() or b'{}'), time.time() - started


def main():
    parser = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    parser.add_argument('--base', required=True, help='the platform, e.g. http://localhost:8081')
    parser.add_argument('--career', help='a career id to review against, e.g. C001')
    parser.add_argument('--repeat', type=int, default=1)
    parser.add_argument('fixtures', nargs='*', default=['short', 'typical', 'long'])
    args = parser.parse_args()
    token = os.environ.get('CV_TOKEN')
    if not token:
        sys.exit('Set CV_TOKEN to a signed-in student\'s token (never pass it on the command line).')

    marker = f'MARKER-{uuid.uuid4()}'
    print(json.dumps({'marker': marker}), flush=True)
    times = []
    for _ in range(args.repeat):
        for name in args.fixtures:
            text = (FIXTURES / f'{name}.txt').read_text(encoding='utf-8')
            status, body, seconds = review(args.base, token, docx(text, marker), args.career)
            row = {'cv': name, 'words': len(text.split()), 'career': args.career, 'status': status,
                   'seconds': round(seconds, 1)}
            if status == 201:
                times.append(seconds)
                cv = flat(text)
                quotes = [s['quote'] for p in PANELS for s in body[p] if s['quote']]
                quotes += [e['quote'] for e in (body.get('relevance') or []) if e['shown']]
                labels = [s['section'] for p in PANELS for s in body[p]]
                row.update({'kept': {p: len(body[p]) for p in PANELS},
                            'shown_skills': sum(e['shown'] for e in (body.get('relevance') or [])),
                            'quotes': len(quotes), 'quotes_in_cv': sum(flat(q) in cv for q in quotes),
                            'labels': labels, 'labels_not_short': sum(not short_label(l) for l in labels),
                            'labels_odd_form': sum(odd_form(l) for l in labels)})
            else:
                row['detail'] = body.get('detail')
            print(json.dumps(row), flush=True)
    if times:
        print(json.dumps({'reviews': len(times), 'median_s': round(statistics.median(times), 1),
                          'slowest_s': round(max(times), 1)}), flush=True)


if __name__ == '__main__':
    main()
