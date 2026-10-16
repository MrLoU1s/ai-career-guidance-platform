"""Time chat answers through the running platform (NFR-02; task 5.13, item B1).

Asks a short fixed list of questions, each in a conversation of its own, exactly as the browser does (POST
/api/conversations, then POST /api/conversations/{id}/messages), and prints one JSON line per question: the time, the
status and the words in the answer. It ends with the median and the slowest time. With --answers FILE it also writes
the question and answer text to that file, so two runs can be compared for the same kind of answer.

The first question is a warm-up and is not counted: it absorbs a model that has just been loaded. The questions are the
script's own and are not from the sealed evaluation sets. The prompt is built by the platform's own code, so this
measures what students get. For the full 30-question run on the server, use the documentation repository's
Resources/Datasets/tools/latency_harness.py (Decision 50); this is its small local counterpart.

Usage (from the repository root, with a signed-in student's token in an environment variable, never on the command
line or in a file):
    CHAT_TOKEN=<token> python -I scripts/measure-chat.py --base http://localhost:<HTTP_PORT> [--answers FILE]
"""
import argparse
import json
import os
import statistics
import sys
import time
import urllib.error
import urllib.request

WARM_UP = 'What is a CV for?'
QUESTIONS = [
    'What should I put at the top of my CV?',
    'How do I prepare for a job interview?',
    'What is the STAR method?',
    'How do I start planning my career?',
    'What does a Data Analyst do?',
]


def call(base, token, method, path, body=None, timeout=400):
    data = None if body is None else json.dumps(body).encode()
    request = urllib.request.Request(base + path, data=data, method=method, headers={
        'Authorization': 'Bearer ' + token, 'Content-Type': 'application/json'})
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            return response.status, json.loads(response.read() or b'null')
    except urllib.error.HTTPError as error:
        return error.code, None


def ask(base, token, question):
    status, conversation = call(base, token, 'POST', '/api/conversations')
    if status != 201:
        sys.exit(f'could not start a conversation (HTTP {status})')
    started = time.perf_counter()
    status, answer = call(base, token, 'POST', f"/api/conversations/{conversation['conversationId']}/messages",
                          {'question': question})
    return status, answer, time.perf_counter() - started


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--base', required=True)
    parser.add_argument('--answers')
    args = parser.parse_args()
    token = os.environ.get('CHAT_TOKEN')
    if not token:
        sys.exit('Put a signed-in student\'s token in CHAT_TOKEN.')
    base = args.base.rstrip('/')

    status, _, seconds = ask(base, token, WARM_UP)
    print(json.dumps({'question': 'warm-up (not counted)', 'status': status, 'seconds': round(seconds, 1)}), flush=True)

    times, transcript = [], []
    for question in QUESTIONS:
        status, answer, seconds = ask(base, token, question)
        text = answer['content'] if answer else ''
        words = len(text.split())
        print(json.dumps({'question': question, 'status': status, 'seconds': round(seconds, 1), 'words': words}),
              flush=True)
        if status == 200:
            times.append(seconds)
        transcript.append(f'Q: {question}\nA: {text}\n')
    if times:
        print(json.dumps({'answered': len(times), 'of': len(QUESTIONS), 'median_seconds': round(statistics.median(times), 1),
                          'slowest_seconds': round(max(times), 1)}))
    if args.answers:
        with open(args.answers, 'w', encoding='utf-8') as out:
            out.write('\n'.join(transcript))
    sys.exit(0 if len(times) == len(QUESTIONS) else 1)


main()
