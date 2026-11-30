"""rag-eval (D15): hỏi lần lượt các câu trong rag-eval-questions.json qua BE thật (POST /chat/messages, SSE), chấm tự
động theo mẫu và ghi kết quả JSON. Cần BE + Ollama đang chạy và một tài khoản (user được 60 câu/giờ; khách chỉ 20).

  python -I scripts/rag-eval.py --base http://localhost:8085 --email X --password Y [--only P1,H2] [--out FILE]

Mật khẩu chỉ dùng để đăng nhập (đăng nhập lại trước mỗi câu vì access token sống 15 phút), không ghi ra file.
"""
import argparse
import json
import re
import sys
import time
import unicodedata
import urllib.error
import urllib.request
from pathlib import Path

HERE = Path(__file__).resolve().parent


def norm(text: str) -> str:
    s = unicodedata.normalize('NFD', text.lower()).replace('đ', 'd')
    s = ''.join(c for c in s if unicodedata.category(c) != 'Mn')
    # bỏ dấu ngăn nghìn giữa các chữ số: 900.000 → 900000 (giữ "3,5 triệu")
    s = re.sub(r'(?<=\d)[.,   ](?=\d{3}\b)', '', s)
    return re.sub(r'[ \t]+', ' ', s)


def grade(item, answer, done):
    t = norm(answer)
    reasons = []
    for p in item.get('must', []):
        if not re.search(p, t):
            reasons.append(f'thiếu /{p}/')
    if item.get('any') and not any(re.search(p, t) for p in item['any']):
        reasons.append('không khớp mẫu nào trong any')
    for p in item.get('not', []):
        if re.search(p, t):
            reasons.append(f'có /{p}/')
    if 'planner' in item and (done or {}).get('suggestPlanner') != item['planner']:
        reasons.append('suggestPlanner sai')
    return not reasons, reasons


def login(base, email, password, attempts=4):
    # Ollama ăn hết CPU thì Hikari có thể mất kết nối Postgres → 500 thoáng qua (BACKLOG "Review D14"): thử lại
    for i in range(attempts):
        req = urllib.request.Request(base + '/api/v1/auth/login', method='POST',
                                     data=json.dumps({'email': email, 'password': password}).encode(),
                                     headers={'Content-Type': 'application/json'})
        try:
            with urllib.request.urlopen(req, timeout=30) as r:
                return json.load(r)['accessToken']
        except urllib.error.HTTPError as e:
            if e.code < 500 and e.code != 429 or i == attempts - 1:
                raise
            print(f'    đăng nhập lỗi {e.code}, thử lại sau {15 * (i + 1)} s', flush=True)
            time.sleep(15 * (i + 1))


def ask(base, token, question, session):
    body = {'message': question}
    if session:
        body['sessionId'] = session
    req = urllib.request.Request(base + '/api/v1/chat/messages', method='POST', data=json.dumps(body).encode(),
                                 headers={'Content-Type': 'application/json', 'Accept': 'text/event-stream',
                                          'Authorization': 'Bearer ' + token})
    t0 = time.time()
    first = None
    meta = done = error = None
    tokens = []
    event, data = None, []
    with urllib.request.urlopen(req, timeout=600) as r:
        for raw in r:
            line = raw.decode('utf-8').rstrip('\r\n')
            if line == '':
                if event and data:
                    d = json.loads('\n'.join(data))
                    if event == 'meta':
                        meta = d
                    elif event == 'token':
                        if first is None:
                            first = time.time() - t0
                        tokens.append(d.get('t', ''))
                    elif event == 'done':
                        done = d
                    elif event == 'error':
                        error = d.get('code')
                event, data = None, []
                continue
            if line.startswith(':'):
                continue
            k, _, v = line.partition(':')
            v = v[1:] if v.startswith(' ') else v
            if k == 'event':
                event = v
            elif k == 'data':
                data.append(v)
    return {'answer': ''.join(tokens), 'meta': meta, 'done': done, 'error': error,
            'firstTokenS': None if first is None else round(first, 1), 'totalS': round(time.time() - t0, 1)}


def main():
    sys.stdout.reconfigure(encoding='utf-8')  # console Windows mặc định cp1252; `-I` bỏ qua PYTHONIOENCODING
    ap = argparse.ArgumentParser()
    ap.add_argument('--base', default='http://localhost:8085')
    ap.add_argument('--email', required=True)
    ap.add_argument('--password', required=True)
    ap.add_argument('--only', default='')
    ap.add_argument('--out', default=str(HERE / 'rag-eval-result.json'))
    ap.add_argument('--resume', action='store_true', help='giữ kết quả cũ trong --out, chỉ hỏi các câu chưa có')
    a = ap.parse_args()
    items = json.loads((HERE / 'rag-eval-questions.json').read_text(encoding='utf-8'))['questions']
    only = {x for x in a.only.split(',') if x}
    sessions = {}
    results = []
    if a.resume and Path(a.out).exists():
        results = json.loads(Path(a.out).read_text(encoding='utf-8'))
        for r in results:
            if r.get('sessionId'):
                sessions.setdefault(r.get('session'), r['sessionId'])
    done_ids = {r['id'] for r in results}
    for it in items:
        if it['id'] in done_ids:
            continue
        if only and it['id'] not in only and not (it.get('grade') is False and any(
                o in only for o in [x['id'] for x in items if x.get('session') == it.get('session')])):
            continue
        try:
            token = login(a.base, a.email, a.password)
            res = ask(a.base, token, it['q'], sessions.get(it.get('session')))
        except Exception as e:  # lỗi môi trường: ghi lại, câu này tính là sai, chạy tiếp
            res = {'answer': '', 'meta': None, 'done': None, 'error': f'EXCEPTION {e}', 'firstTokenS': None, 'totalS': None}
        if it.get('session') and res['meta']:
            sessions[it['session']] = res['meta']['sessionId']
        graded = it.get('grade', True)
        ok, reasons = grade(it, res['answer'], res['done']) if graded and not res['error'] else (False, [res['error'] or ''])
        row = {'id': it['id'], 'kind': it['kind'], 'q': it['q'], 'graded': graded, 'ok': ok if graded else None,
               'session': it.get('session'), 'sessionId': (res['meta'] or {}).get('sessionId'),
               'reasons': reasons if graded else [], **res,
               'warnings': (res['done'] or {}).get('warnings', []),
               'places': [p['slug'] for p in (res['done'] or {}).get('places', [])]}
        results.append(row)
        mark = '—' if not graded else ('ĐÚNG' if ok else 'SAI')
        print(f"{it['id']:3} {mark:4} đầu {row['firstTokenS']} s / {row['totalS']} s  {it['q']}", flush=True)
        if graded and not ok:
            print('    ', '; '.join(reasons), '|', res['answer'][:200].replace('\n', ' '), flush=True)
        Path(a.out).write_text(json.dumps(results, ensure_ascii=False, indent=1), encoding='utf-8')
    g = [r for r in results if r['graded']]
    passed = sum(1 for r in g if r['ok'])
    print(f'\nĐúng {passed}/{len(g)} = {100 * passed / max(1, len(g)):.0f}%')
    return 0


if __name__ == '__main__':
    sys.exit(main())
