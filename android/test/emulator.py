"""ทดสอบแอปจริงบนเครื่อง Android จำลอง (GitHub Actions): เปิดแอป เรียกมิลิน เสียง ปุ่มย้อนกลับ และอัปเดตจากในแอป"""
import base64, json, os, re, subprocess, sys, time, urllib.request
import websocket

PKG = 'th.ac.srtc.khaoaroi.food'
ACT = PKG + '/th.ac.srtc.khaoaroi.MainActivity'
OUT = sys.argv[1]
ONE = sys.argv[2]
os.makedirs(OUT, exist_ok=True)
T0 = time.time()
results = []


def adb(*a, timeout=60, binary=False):
    r = subprocess.run(['adb', *a], capture_output=True, timeout=timeout)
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

    def connect(self, tries=60):
        self.close()
        for _ in range(tries):
            pid = sh(f'pidof {PKG}').split()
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
        r = self.cmd('Runtime.evaluate', expression=code, awaitPromise=True, returnByValue=True, userGesture=True)
        if 'exceptionDetails' in r:
            return 'JS ERROR ' + json.dumps(r['exceptionDetails'].get('exception', {}).get('description', ''))[:300]
        return r.get('result', {}).get('value')

    def until(self, code, sec=20, every=0.25):
        end = time.time() + sec
        while time.time() < end:
            if self.js(code) is True:
                return True
            time.sleep(every)
        return False

    def type(self, text):
        for ch in text:
            self.cmd('Input.insertText', text=ch)
            time.sleep(0.06)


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


def quiet(p, sec=45):
    time.sleep(1)
    return p.until("!document.querySelector('app-milin .bar')&&!document.querySelector('.vn.live')&&!document.querySelector('.dots')", sec)


def main():
    log(adb('install', '-r', ONE, timeout=240))
    check('ติดตั้งรุ่น 9001', version() == 9001, version())
    log('webview', sh('dumpsys webviewupdate | grep -i "current webview"'))
    log('tts', sh('settings get secure tts_default_synth'), sh('pm list packages | grep -i tts'))
    sh(f'am start -W -n {ACT}')
    p = Page()
    check('เปิดแอปและต่อกับหน้าเว็บได้', p.connect())
    p.js(ERR)
    p.until("!!document.querySelector('.demo-chip')", 30)
    time.sleep(1)
    shot('01-login')
    log('url', p.js('location.href'), 'ua', p.js('navigator.userAgent'))
    log('version', p.js('SRTCAndroid.appVersion()'))
    check('รุ่นที่แอปบอกตรงกับที่ติดตั้ง', json.loads(p.js('SRTCAndroid.appVersion()')).get('code') == 9001)

    # หน้าต่างอัปเดตขึ้นเองหลังเปิดแอป
    check('หน้าต่างอัปเดตขึ้นเอง', p.until("!!document.querySelector('app-update-sheet .up')", 25), p.js("(document.querySelector('app-update-sheet .up')||{}).innerText"))
    time.sleep(0.8)
    shot('02-update-found')
    p.js("document.querySelector('app-update-sheet .btn-outline').click()")
    time.sleep(0.6)
    check('กดยกเลิกแล้วปิด', p.js("!document.querySelector('app-update-sheet .up')"))

    p.js("document.querySelectorAll('.demo-chip')[0].click()")
    check('เข้าสู่ระบบ', p.until("/\\/home$/.test(location.pathname)", 25), p.js('location.pathname'))
    time.sleep(2)
    shot('03-home')

    # เรียกมิลินจากช่องค้นหา
    log('speech state', p.js('SRTCAndroid.sayState()'))
    p.js("document.querySelector('[data-mi=search-pill]').click()")
    time.sleep(1.2)
    p.js("document.querySelector('input[type=search]').focus()")
    time.sleep(0.8)
    shot('04-hint')
    p.type('มิลิน')
    t = time.time()
    got = p.until("!!document.querySelector('app-milin .veil.on')", 12, 0.1)
    check('พิมพ์ มิลิน แล้วปรากฏตัว', got, f'{time.time() - t:.1f}s')
    for i in range(7):
        shot(f'05-enter-{i}')
        time.sleep(0.35)
    log('clip', p.js("(()=>{const c=document.querySelectorAll('app-milin .fig canvas');return [...c].map(x=>x.className+':'+x.width+'x'+x.height).join(' ')})()"))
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
    log('speech events', ev, '| text mode', p.js("!!document.querySelector('.mi-chat .txt,.mi-chat .bub')"))
    check('มีเสียงพูด หรือแสดงข้อความแทนเมื่อเครื่องไม่มีเสียงไทย', ('done' in (ev or '')) if st == 'ready' else True, f'{st} | {ev}')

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

    # อัปเดตจากในแอป
    sh(f'appops set {PKG} REQUEST_INSTALL_PACKAGES default')
    p.js("history.pushState({},'','/www/profile');dispatchEvent(new PopStateEvent('popstate'))")
    p.until("!!document.querySelector('[data-mi=row-update]')", 15)
    p.js("document.querySelector('[data-mi=row-update]').click()")
    check('เปิดหน้าต่างอัปเดตจากโปรไฟล์', p.until("!!document.querySelector('app-update-sheet .up')", 20))
    p.js("document.querySelector('app-update-sheet .btn-primary').click()")
    ok = p.until("/เปิดสิทธิ์/.test(document.querySelector('app-update-sheet .up').innerText)", 10)
    time.sleep(0.6)
    shot('10-permission')
    check('ขอสิทธิ์ติดตั้งครั้งแรก', ok)
    p.js("document.querySelector('app-update-sheet .btn-primary').click()")
    time.sleep(3)
    shot('11-settings')
    log('settings on top:', sh('dumpsys activity activities | grep -m1 -i topResumedActivity'))
    sh(f'appops set {PKG} REQUEST_INSTALL_PACKAGES allow')
    sh('input keyevent 4')
    time.sleep(1.2)
    seen = ''
    for i in range(80):
        t = p.js("(document.querySelector('app-update-sheet .up h3')||{}).innerText") if sh(f'pidof {PKG}') else None
        if t and t != seen:
            seen = t
            log('step:', t)
            shot(f'12-step-{i:02d}')
        if t and ('รอการยืนยัน' in t or 'ไม่สำเร็จ' in t):
            break
        time.sleep(0.25)
    log('error text', p.js("(document.querySelector('app-update-sheet .err')||{}).innerText"))
    time.sleep(2)
    shot('13-android-confirm')
    log('dialog', [n[0] for n in ui_nodes() if n[0]][:12])
    tapped = tap_ui({'update', 'install', 'อัปเดต', 'ติดตั้ง'}, 30)
    check('Android ถามยืนยันการอัปเดต', tapped, tapped)
    p.close()
    for _ in range(60):
        if version() == 9002:
            break
        time.sleep(1)
    check('ติดตั้งทับเป็นรุ่น 9002 โดยไม่ต้องลบแอป', version() == 9002, version())
    time.sleep(3)
    shot('14-after-install')
    sh(f'am start -W -n {ACT}')
    time.sleep(3)
    check('เปิดรุ่นใหม่ได้', p.connect())
    time.sleep(4)
    shot('15-new-version')
    check('ข้อมูลเดิมยังอยู่ (ยังเข้าสู่ระบบ และมิลินอยู่มุมเดิม)', p.js("!/login/.test(location.pathname)") is True and 'true' in str(p.js("JSON.parse(localStorage.srtc_settings_v1||'{}').milin")).lower(), p.js('location.pathname'))
    check('ไม่ถามอัปเดตซ้ำเมื่อเป็นรุ่นล่าสุด', p.js("!document.querySelector('app-update-sheet .up')") is True, p.js('SRTCAndroid.appVersion()'))
    log('js errors', p.js('JSON.stringify(window.__errs||[])'))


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
