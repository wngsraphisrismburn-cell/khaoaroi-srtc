#!/usr/bin/env python3
"""ตรวจว่าไฟล์ .apk ที่เซ็นแล้ว มีเนื้อหาตรงกับที่ GitHub สร้างจากซอร์สในนี้ทุกไฟล์ (ต่างกันได้แค่ลายเซ็น)

ใช้: python3 android/tools/same_apk.py <ที่เพิ่งสร้าง.apk> <ที่เซ็นแล้ว.apk>   ตรงกัน = จบด้วย 0
"""
import sys
import zipfile


def entries(path: str) -> dict:
    with zipfile.ZipFile(path) as z:
        # META-INF เก็บเลข commit และลายเซ็นแบบเก่า ไม่ใช่ส่วนที่แอปใช้ทำงาน
        return {i.filename: (i.CRC, i.file_size) for i in z.infolist() if not i.filename.startswith('META-INF/')}


def main() -> int:
    built, signed = entries(sys.argv[1]), entries(sys.argv[2])
    diff = sorted(n for n in built.keys() | signed.keys() if built.get(n) != signed.get(n))
    for n in diff[:20]:
        print('ไม่ตรง:', n)
    print(f'{len(built)} ไฟล์ ' + (f'ไม่ตรงกัน {len(diff)} ไฟล์' if diff else 'ตรงกันทั้งหมด'))
    return 1 if diff else 0


sys.exit(main())
