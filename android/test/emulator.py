"""ทดสอบแอปจริงบนเครื่อง Android จำลอง (GitHub Actions): เปิดแอป เรียกมิลิน เสียง ปุ่มย้อนกลับ และอัปเดตจากในแอป"""
import base64, json, os, re, subprocess, sys, time, urllib.request
import websocket

PKG = 'th.ac.srtc.khaoaroi.food'
ACT = PKG + '/th.ac.srtc.khaoaroi.MainActivity'
OUT = sys.argv[1]
ONE = sys.argv[2]
NEXT = sys.argv[3]
os.makedirs(OUT, exist_ok=True)
T0 = time.time()
results = []


def adb(*a, timeout=60, binary=False):
    try:
        r = subprocess.run(['adb', *a], capture_output=True, timeout=timeout)
    except subprocess.TimeoutExpired:
        log('adb timeout', a[:4])
        return b'' if binary else ''
    return r.stdout if binary else (r.stdout + r.stderr).decode('utf-8', 'replace').strip()


def sh(c, **k):
    return adb('shell', c, **k)


def log(*a):
    print(f'[{time.time() - T0:6.1f}]', *a, flush=True)


def shot(name):
    with open(f'{OUT}/{name}.png', 'wb') as f:
        f.write(adb('exec-out', 'screencap', '-p', binary=True))


def check(name, ok, detail=''):
    results.append((name, bool(ok), str(detail)))
    log('PASS' if ok else 'FAIL', name, detail)


class Page:
    """คุยกับ WebView ผ่าน Chrome DevTools"""

    def __init__(self):
        self.n = 0
        self.ws = None
        self.keep = True

    def connect(self, tries=60):
        self.close()
        for n in range(tries):
            pid = sh(f'pidof {PKG}').split()
            if not pid and n == 3 and self.keep:
                # เครื่องจำลองปิดแอปไปพร้อมบริการของ Google ที่กำลังอัปเดตตัวเอง
                log('app was closed by the system, opening again')
                sh(f'am start -W -n {ACT}')
            if pid:
                adb('forward', 'tcp:9222', f'localabstract:webview_devtools_remote_{pid[0]}')
                try:
                    tabs = json.load(urllib.request.urlopen('http://127.0.0.1:9222/json', timeout=5))
                    t = [x for x in tabs if x.get('type') == 'page' and 'appassets' in x.get('url', '')]
                    if t:
                        self.ws = websocket.create_connection(t[0]['webSocketDebuggerUrl'], timeout=40, suppress_origin=True)
                        return True
                except Exception as e:
                    last = e
            time.sleep(1)
        log('devtools not reachable')
        return False

    def close(self):
        if self.ws:
            try:
                self.ws.close()
            except Exception:
                pass
        self.ws = None

    def cmd(self, method, **p):
        self.n += 1
        self.ws.send(json.dumps({'id': self.n, 'method': method, 'params': p}))
        while True:
            m = json.loads(self.ws.recv())
            if m.get('id') == self.n:
                return m.get('result', m)

    def js(self, code):
        try:
            r = self.eval(code)
        except (websocket.WebSocketTimeoutException, websocket.WebSocketConnectionClosedException, ConnectionError) as e:
            # หน้าเว็บถูกเปิดใหม่ (Android สร้างหน้าจอใหม่) หรือเครื่องจำลองช้า
            log('reconnecting:', type(e).__name__)
            self.connect(20)
            r = self.eval(code)
        if 'exceptionDetails' in r:
            return 'JS ERROR ' + json.dumps(r['exceptionDetails'].get('exception', {}).get('description', ''))[:300]
        return r.get('result', {}).get('value')

    def eval(self, code):
        return self.cmd('Runtime.evaluate', expression=code, awaitPromise=True, returnByValue=True, userGesture=True)

    def until(self, code, sec=20, every=0.25):
        end = time.time() + sec
        while time.time() < end:
            if self.js(code) is True:
                return True
            time.sleep(every)
        return False

    def type(self, text):
        self.cmd('Input.insertText', text=text)
        time.sleep(0.3)


def ui_nodes():
    sh('uiautomator dump /sdcard/u.xml', timeout=60)
    x = adb('exec-out', 'cat', '/sdcard/u.xml')
    return [(m.group(1), m.group(2), tuple(map(int, m.groups()[2:]))) for m in re.finditer(r'text="([^"]*)" resource-id="([^"]*)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)]


def tap_ui(words, sec=30):
    end = time.time() + sec
    while time.time() < end:
        for text, rid, (a, b, c, d) in ui_nodes():
            if text.strip().lower() in words:
                sh(f'input tap {(a + c) // 2} {(b + d) // 2}')
                return text
        time.sleep(1)
    return None


def version():
    m = re.search(r'versionCode=(\d+)', sh(f'dumpsys package {PKG}'))
    return int(m.group(1)) if m else 0


ERR = "window.__errs=window.__errs||[];if(!window.__hook){window.__hook=1;addEventListener('error',e=>__errs.push(String(e.message)));addEventListener('unhandledrejection',e=>__errs.push(String(e.reason)))}"


def ask(p, text):
    if p.js("!!document.querySelector('.mi-chat')") is not True:
        p.js("document.querySelector('app-milin button.hit').click()")
        time.sleep(0.8)
    p.js("document.querySelector('.say input').focus()")
    p.type(text)
    p.js("document.querySelector('.say form,form.say,.say').requestSubmit?document.querySelector('.say form,form.say,.say').requestSubmit():document.querySelector('.say button').click()")


BOX = []


def tap(p, sel):
    """แตะด้วยนิ้วจริงตรงกลางของปุ่ม (ผ่านระบบอินพุตของ Android)"""
    if not BOX:
        m = re.search(r'WebView\{\S+ \S+ \S+ (\d+),(\d+)-(\d+),(\d+)', sh('dumpsys activity top', timeout=90))
        BOX.extend([int(m.group(1)), int(m.group(2))] if m else [0, 128])
        log('webview at', BOX, 'read from the view tree' if m else 'GUESSED')
    x, y = json.loads(p.js(f"(()=>{{const r=document.querySelector({json.dumps(sel)}).getBoundingClientRect();return JSON.stringify([(r.left+r.width/2)*devicePixelRatio,(r.top+r.height/2)*devicePixelRatio])}})()"))
    sh(f'input tap {round(BOX[0] + x)} {round(BOX[1] + y)}')


def quiet(p, sec=45):
    time.sleep(1)
    return p.until("!document.querySelector('app-milin .bar')&&!document.querySelector('.vn.live')&&!document.querySelector('.dots')", sec)


def main():
    log(adb('install', '-r', ONE, timeout=240))
    check('ติดตั้งรุ่น 9001', version() == 9001, version())
    log('webview', sh('dumpsys webviewupdate | grep -i "current webview"'))
    log('screen', sh('wm size'), sh('wm density'))
    log('tts', sh('settings get secure tts_default_synth'), sh('pm list packages | grep -i tts'))
    sh(f'am start -W -n {ACT}')
    # หลังติดตั้งครั้งแรก Android มักสร้างหน้าจอใหม่หนึ่งครั้ง รอให้ผ่านก่อน
    time.sleep(14)
    p = Page()
    check('เปิดแอปและต่อกับหน้าเว็บได้', p.connect())
    p.js(ERR)
    p.until("!!document.querySelector('.demo-chip')", 30)
    time.sleep(1)
    shot('01-login')
    log('url', p.js('location.href'), 'ua', p.js('navigator.userAgent'))
    log('version', p.js('SRTCAndroid.appVersion()'))
    check('รุ่นที่แอปบอกตรงกับที่ติดตั้ง', json.loads(p.js('SRTCAndroid.appVersion()')).get('code') == 9001)

    if os.environ.get('ONLY') == 'second':
        login(p)
        second(p, 9001)
        return

    # หน้าต่างอัปเดตขึ้นเองหลังเปิดแอป
    check('หน้าต่างอัปเดตขึ้นเอง', p.until("!!document.querySelector('app-update-sheet .up')", 25), p.js("(document.querySelector('app-update-sheet .up')||{}).innerText"))
    time.sleep(0.8)
    shot('02-update-found')
    p.js("document.querySelector('app-update-sheet .btn-outline').click()")
    time.sleep(0.6)
    check('กดยกเลิกแล้วปิด', p.js("!document.querySelector('app-update-sheet .up')"))

    pid = sh(f'pidof {PKG}')
    p.close()
    sh('settings put system font_scale 1.15')
    time.sleep(3)
    sh('settings put system font_scale 1.0')
    time.sleep(4)
    check('เปลี่ยนขนาดตัวอักษรของเครื่องแล้วแอปไม่เด้ง', sh(f'pidof {PKG}') == pid, f'{pid} -> {sh(f"pidof {PKG}")}')
    p.connect()
    p.js(ERR)
    login(p)
    # ถามอีกครั้งหลังแอปเปิดใหม่ไม่ได้ เพราะเพิ่งกดยกเลิกไป
    time.sleep(2)
    shot('03-home')

    # เรียกมิลินจากช่องค้นหา
    log('speech state', p.js('SRTCAndroid.sayState()'))
    p.js("document.querySelector('[data-mi=search-pill]').click()")
    time.sleep(1.2)
    tap(p, 'input[type=search]')
    time.sleep(2.5)
    shot('04-keyboard-hint')
    log('innerHeight with keyboard', p.js('innerHeight'), sh('dumpsys input_method | grep -m1 mInputShown'))
    sh('input text milin')
    t = time.time()
    got = p.until("!!document.querySelector('app-milin .veil.on')", 12, 0.1)
    check('พิมพ์ มิลิน แล้วปรากฏตัว', got, f'{time.time() - t:.1f}s')
    check('คำใบ้ไม่ค้างอยู่ตอนปรากฏตัว', p.js("!document.querySelector('app-milin-hint .hint')"))
    for i in range(9):
        shot(f'05-enter-{i}')
        time.sleep(0.35)
    log('clip', p.js("(()=>{const c=document.querySelectorAll('app-milin .fig canvas');return [...c].map(x=>x.className+':'+x.width+'x'+x.height).join(' ')})()"))
    log('figure', p.js("(()=>{const r=document.querySelector('app-milin .fig').getBoundingClientRect();return [innerWidth,innerHeight,Math.round(r.left+r.width/2),Math.round(r.top+r.height/2),Math.round(r.width)].join()})()"))
    check('ย่อลงมุมขวาแล้วเปิดกล่องคุย', p.until("!!document.querySelector('.mi-chat')", 30))
    time.sleep(1.5)
    shot('06-chat')
    st = p.js('SRTCAndroid.sayState()')
    for _ in range(20):
        if st != 'loading':
            break
        time.sleep(1)
        st = p.js('SRTCAndroid.sayState()')
    log('speech state', st)

    # ถามแล้วพูด
    p.js("window.__say=[];(()=>{const f=window.__srtcSay;window.__srtcSay=(t,id,a,b)=>{__say.push(t);f&&f(t,id,a,b)}})()")
    ask(p, 'สวัสดี')
    time.sleep(2.5)
    shot('07-answer')
    quiet(p)
    ev = p.js('__say.join(",")')
    text = p.js("!!document.querySelector('.mi-chat .txt')")
    log('speech events', ev, '| text shown', text)
    check('คำตอบมีเสียงพูด หรือมีข้อความให้อ่านเมื่อไม่มีเสียงออก', 'start' in (ev or '') or text is True, f'{st} | text {text} | {(ev or "")[:60]}')

    # พิมพ์คุยด้วยแป้นพิมพ์บนจอ
    tap(p, '.say input')
    time.sleep(2.2)
    shot('07-chat-keyboard')
    sh('input text hello')
    time.sleep(0.6)
    sh('input keyevent 66')
    time.sleep(2.5)
    shot('07-chat-sent')
    quiet(p)
    sh('input keyevent 111')
    time.sleep(1)

    # สั่งข้าว: บินไปกดให้จริง
    ask(p, 'ครัวป้าแดง กะเพราหมูสับไข่ดาว 2 จาน')
    time.sleep(4)
    shot('08-order-1')
    time.sleep(2.5)
    shot('08-order-2')
    p.until("location.pathname.endsWith('/cart')", 40)
    quiet(p)
    time.sleep(1)
    shot('09-cart')
    cart = p.js("sessionStorage.srtc_cart_v1?JSON.parse(sessionStorage.srtc_cart_v1).lines.map(l=>l.name+' x'+l.qty).join():''")
    check('มิลินใส่ตะกร้าให้ถูกต้อง', 'x2' in (cart or ''), cart)

    # ปุ่มย้อนกลับของเครื่องปิดกล่องคุยก่อน
    p.js("document.querySelector('.mi-chat')||document.querySelector('app-milin button.hit').click()")
    time.sleep(1.2)
    before = p.js('location.pathname')
    sh('input keyevent 4')
    time.sleep(1.5)
    check('ปุ่มย้อนกลับปิดกล่องคุยก่อน', p.js("!document.querySelector('.mi-chat')") is True and p.js('location.pathname') == before, before)
    sh('input keyevent 4')
    time.sleep(1.5)
    check('กดอีกครั้งจึงย้อนหน้า', p.js('location.pathname') != before, p.js('location.pathname'))

    fps = p.js("new Promise(r=>{let n=0,t=performance.now();const f=()=>{n++;performance.now()-t<2000?requestAnimationFrame(f):r(Math.round(n/2))};f()})")
    log('fps with Milin docked', fps)

    # ---------- อัปเดต รอบที่ 1: Android ถามยืนยัน (เหมือน Android 8 ถึง 11) ----------
    open_update(p)
    p.js("document.querySelector('app-update-sheet .btn-primary').click()")
    ok = p.until("/เปิดสิทธิ์/.test(document.querySelector('app-update-sheet .up').innerText)", 10)
    time.sleep(0.6)
    shot('10-permission')
    check('ขอสิทธิ์ติดตั้งครั้งแรก', ok)
    p.js("document.querySelector('app-update-sheet .btn-primary').click()")
    time.sleep(3)
    shot('11-settings')
    check('เปิดหน้าให้สิทธิ์ของ Android', 'settings' in sh('dumpsys activity activities | grep -i topResumedActivity').lower())
    sh(f'appops set {PKG} REQUEST_INSTALL_PACKAGES allow')
    sh('input keyevent 4')
    p.keep = False
    watch(p, '12-ask', ('รอการยืนยัน', 'ไม่สำเร็จ'))
    time.sleep(2)
    shot('13-android-confirm')
    log('dialog', [n[0] for n in ui_nodes() if n[0]][:12])
    tapped = tap_ui({'update', 'install', 'อัปเดต', 'ติดตั้ง'}, 30)
    check('Android ถามยืนยันการอัปเดต', tapped, tapped)
    p.close()
    landed(p, 9002, '14')

    second(p)


def second(p, start=9002):
    # ---------- รอบที่ 2: ติดตั้งเงียบ (Android 12 ขึ้นไป) และแอปถูกปิดตอนไปเปิดสิทธิ์ (Android 11) ----------
    log(subprocess.run(['gh', 'release', 'upload', os.environ['TAG'], NEXT, '--clobber'], capture_output=True, text=True))
    feed = f"https://github.com/{os.environ['GITHUB_REPOSITORY']}/releases/download/{os.environ['TAG']}/version.json"
    for i in range(40):
        # หน้า Releases ใช้เวลาครู่หนึ่งกว่าไฟล์ใหม่จะแทนไฟล์เดิม
        try:
            got = json.load(urllib.request.urlopen(feed, timeout=10)).get('versionCode')
        except Exception as e:
            got = type(e).__name__
        if got == 9003:
            break
        time.sleep(4)
    log('feed now says', got, f'after {i * 4}s')
    time.sleep(15)
    # ถอนสิทธิ์แล้ว Android จะปิดแอปทันที จึงต้องเปิดใหม่และเข้าบัญชีทดลองอีกครั้ง
    p.close()
    sh(f'appops set {PKG} REQUEST_INSTALL_PACKAGES default')
    time.sleep(2)
    sh(f'am start -W -n {ACT}')
    time.sleep(2)
    p.connect()
    login(p)
    open_update(p)
    log('sheet', p.js("document.querySelector('app-update-sheet .up').innerText"))
    p.js("document.querySelector('app-update-sheet .btn-primary').click()")
    p.until("/เปิดสิทธิ์/.test(document.querySelector('app-update-sheet .up').innerText)", 10)
    p.js("document.querySelector('app-update-sheet .btn-primary').click()")
    time.sleep(2)
    p.close()
    sh(f'appops set {PKG} REQUEST_INSTALL_PACKAGES allow')
    sh(f'am force-stop {PKG}')
    time.sleep(1)
    sh(f'am start -W -n {ACT}')
    check('เปิดแอปกลับมาหลังถูกปิด', p.connect())
    p.keep = False
    seen = watch(p, '15-quiet', ('กำลังปิดแอป', 'ไม่สำเร็จ', 'รอการยืนยัน'), 60)
    check('ทำต่อเองหลังได้สิทธิ์ และบอกก่อนปิดแอป', any('กำลังปิดแอป' in x for x in seen), seen)
    p.close()
    landed(p, 9003, '16')


def login(p):
    """เข้าบัญชีทดลอง (บัญชีทดลองออกจากระบบเองทุกครั้งที่ปิดแอป)"""
    p.until("!!document.querySelector('.demo-chip')", 30)
    if p.until("!!document.querySelector('app-update-sheet .up')", 7):
        p.js("document.querySelector('app-update-sheet .btn-outline').click()")
        time.sleep(0.6)
    p.js("document.querySelectorAll('.demo-chip')[0].click()")
    check('เข้าสู่ระบบ', p.until("/\\/home$/.test(location.pathname)", 25), p.js('location.pathname'))


def open_update(p):
    p.js("history.pushState({},'','/www/profile');dispatchEvent(new PopStateEvent('popstate'))")
    p.until("!!document.querySelector('[data-mi=row-update]')", 15)
    p.js("(()=>{if(window.__up)return;window.__up=[];const f=window.__srtcUpdate;window.__srtcUpdate=(t,d)=>{__up.push((performance.now()/1000).toFixed(1)+' '+t+' '+String(d).slice(0,40));f(t,d)}})()")
    was = p.js("!!document.querySelector('app-update-sheet .up')")
    if was is not True:
        p.js("document.querySelector('[data-mi=row-update]').click()")
    log('row pressed at', p.js("(performance.now()/1000).toFixed(1)"), 'sheet already open:', was, '| row says:', p.js("document.querySelector('[data-mi=row-update]').innerText"))
    ok = p.until("!!document.querySelector('app-update-sheet .up')", 45)
    log('events:', p.js("__up.join(' ; ')"), '| toast:', p.js("(document.querySelector('app-toasts')||{}).innerText"), '| now', p.js("(performance.now()/1000).toFixed(1)"))
    check('เปิดหน้าต่างอัปเดตจากโปรไฟล์', ok)


def watch(p, name, stop, sec=40):
    seen = []
    end = time.time() + sec
    while time.time() < end:
        try:
            t = p.js("(document.querySelector('app-update-sheet .up h3')||{}).innerText")
        except Exception as e:
            log('page closed', type(e).__name__)
            break
        if t and (not seen or t != seen[-1]):
            seen.append(t)
            log('step:', t)
            shot(f'{name}-{len(seen)}')
        if t and any(x in t for x in stop):
            break
        time.sleep(0.12)
    return seen


def landed(p, code, name):
    p.keep = True
    for _ in range(60):
        if version() == code:
            break
        time.sleep(1)
    check(f'ติดตั้งทับเป็นรุ่น {code} โดยไม่ต้องลบแอป', version() == code, version())
    time.sleep(3)
    shot(f'{name}-after-install')
    sh(f'am start -W -n {ACT}')
    time.sleep(3)
    check('เปิดรุ่นใหม่ได้', p.connect())
    p.js(ERR)
    time.sleep(6)
    shot(f'{name}-new-version')
    check('ข้อมูลเดิมในเครื่องยังอยู่ครบ', p.js("JSON.parse(localStorage.srtc_settings_v1||'{}').milin===true&&!!localStorage.srtc_mock_db_v2") is True, p.js("Object.keys(localStorage).join()"))
    check('ไม่ถามอัปเดตซ้ำเมื่อเป็นรุ่นล่าสุด', p.js("!document.querySelector('app-update-sheet .up')") is True, p.js('SRTCAndroid.appVersion()'))
    log('js errors', p.js('JSON.stringify(window.__errs||[])'))
    login(p)
    time.sleep(3)
    check('มิลินยังอยู่ที่มุมเดิมหลังอัปเดต', p.js("!!document.querySelector('app-milin .fig')"))
    shot(f'{name}-milin-back')


try:
    main()
except Exception as e:
    import traceback
    traceback.print_exc()
    results.append(('สคริปต์ทำงานจบ', False, repr(e)))
    try:
        shot('99-crash')
    except Exception:
        pass
lc = adb('logcat', '-d', '-v', 'brief', timeout=60)
with open(f'{OUT}/logcat.txt', 'w') as f:
    f.write('\n'.join(l for l in lc.splitlines() if re.search(r'AndroidRuntime|FATAL|chromium|TextToSpeech|TTS|PackageInstaller|khaoaroi', l))[-400000:])
with open(f'{OUT}/results.json', 'w') as f:
    json.dump(results, f, ensure_ascii=False, indent=1)
print('\n===== RESULTS =====')
for n, ok, d in results:
    print('PASS' if ok else 'FAIL', n, '|', d[:200])
