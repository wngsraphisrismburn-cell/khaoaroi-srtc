#!/usr/bin/env python3
"""สร้าง version.json ที่แอปใช้ตรวจว่ามีรุ่นใหม่ (แนบไว้ในหน้า Releases คู่กับไฟล์ .apk)

ใช้: python3 android/tools/make_version.py <ไฟล์.apk> <ลิงก์ดาวน์โหลด.apk> <ไฟล์ผลลัพธ์.json> [versionCode versionName]
เลขรุ่นและรายการ "มีอะไรใหม่" อ่านจาก version.json ที่มากับหน้าแอป (frontend/public/version.json)
"""
import hashlib
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
WWW = os.path.join(HERE, '..', 'app', 'src', 'food', 'assets', 'www', 'version.json')


def main() -> None:
    apk, url, out = sys.argv[1:4]
    with open(WWW, encoding='utf-8') as f:
        v = json.load(f)
    if len(sys.argv) > 5:
        v['versionCode'], v['versionName'] = int(sys.argv[4]), sys.argv[5]
    with open(apk, 'rb') as f:
        data = f.read()
    v.update(apk=url, sha256=hashlib.sha256(data).hexdigest(), size=len(data))
    with open(out, 'w', encoding='utf-8') as f:
        json.dump(v, f, ensure_ascii=False, indent=2)
    print(json.dumps(v, ensure_ascii=False, indent=2))


main()
