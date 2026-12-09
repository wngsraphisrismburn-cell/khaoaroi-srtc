# ข้าวอร่อย SRTC เวอร์ชัน 2.0.0: เว็บไซต์ดาวน์โหลด + แอปข้าวอร่อย + แอปร้านค้า

> **อัปเดต 2.1.0:** เว็บไซต์เหลือแอปเดียว คือแอปข้าวอร่อย (Angular จากโปรเจกต์ srtc-food) ไฟล์ `khaoaroi-food.apk` ตัวเดียวใช้ได้ทั้งนักศึกษา แม่ค้า และแอดมิน
> - แอปบนเว็บ: `web/food/` (สร้างด้วย `npx ng build --configuration web`)
> - แอปใน .apk: Android ตัว `food` ไฟล์อยู่ที่ `android/app/src/food/assets/www/` (สร้างด้วย `npx ng build --configuration apk`)
> - ภาพหน้าจอจริงในโทรศัพท์ 3 มิติ: `web/screens/`
> - Android ตัว `customer` และ `seller` เดิมยังสร้างอยู่ แต่เว็บไซต์ไม่ได้ให้ดาวน์โหลดแล้ว ส่วนด้านล่างเป็นคำอธิบายของเวอร์ชันเดิม

ชุดนี้แยกระบบออกเป็น 3 ส่วน

| ส่วน | ใช้ทำอะไร | อยู่ที่ |
|---|---|---|
| เว็บไซต์ | สมัครบัญชี ดาวน์โหลดแอป ดูวิธีใช้ (โทรศัพท์ 3 มิติ) และหน้าผู้ดูแลระบบ | `web/index.html` |
| แอปข้าวอร่อย | ลูกค้าสั่งอาหาร ตะกร้า ชำระเงิน ติดตามออเดอร์ ดูอัปเดตจากร้าน | `web/app/` และ Android ตัว `customer` |
| แอปร้านค้า | แม่ค้ารายงานร้านเปิด ปิด พิมพ์ของในร้าน กด มี หรือ หมด ส่งถึงลูกค้า รับออเดอร์ ตรวจสลิป | `web/seller/` และ Android ตัว `seller` |

```
khaoaroi-srtc/
├─ web/                      ← อัปโหลดทั้งโฟลเดอร์นี้ขึ้นเซิร์ฟเวอร์
│  ├─ index.html             เว็บไซต์ (สมัคร ดาวน์โหลด วิธีใช้ ผู้ดูแลระบบ)
│  ├─ app/                   แอปข้าวอร่อย (ติดตั้งบน iPhone และคอมพิวเตอร์ได้)
│  ├─ seller/                แอปร้านค้า
│  ├─ downloads/             วางไฟล์ .apk ทั้งสองไว้ที่นี่
│  └─ .htaccess              ตั้งชนิดไฟล์ .apk ให้ Apache
├─ android/                  โปรเจกต์ Android ชุดเดียว สร้างได้สองแอป
└─ .github/workflows/        สร้างไฟล์ .apk อัตโนมัติบน GitHub
```

---

## 1. ขึ้นเว็บไซต์

1. คัดลอกทุกอย่างในโฟลเดอร์ `web` ไปไว้บนเซิร์ฟเวอร์ เช่น XAMPP: `E:\code Xampp\htdocs\khaoaroi\`
2. เปิด `http://localhost/khaoaroi/` แล้วลองเข้าสู่ระบบด้วยบัญชีทดลอง (ท้ายไฟล์นี้)
3. การติดตั้งแอปจากเบราว์เซอร์ (iPhone และคอมพิวเตอร์) ต้องเปิดผ่าน `https://` หรือ `localhost` เท่านั้น

> ไม่ต้องสร้างโฟลเดอร์ใหม่ทับโปรเจกต์ `srtc-food` เดิม ใช้ชื่อโฟลเดอร์ใหม่ เช่น `khaoaroi` จะได้ไม่ปนกัน

## 2. สร้างไฟล์ .apk

ไฟล์ที่ได้: `khaoaroi-srtc.apk` (แอปข้าวอร่อย) และ `khaoaroi-seller.apk` (แอปร้านค้า) ติดตั้งคู่กันในเครื่องเดียวกันได้

### ทางเลือก A: ให้ GitHub สร้างให้ (ไม่ต้องติดตั้งโปรแกรม)

1. สร้าง repository ใหม่บน GitHub (ตั้งเป็น Private ได้)
2. อัปโหลดทุกอย่างในโฟลเดอร์ `khaoaroi-srtc` (ต้องมีโฟลเดอร์ `.github` ด้วย) ผ่านปุ่ม Add file > Upload files หรือ GitHub Desktop
3. ไปที่แท็บ **Actions** > **Build APKs** > **Run workflow** รอประมาณ 5 นาที
4. เปิดงานที่รันเสร็จ เลื่อนลงไปที่ **Artifacts**
   - `khaoaroi-apk` ไฟล์ .apk ทั้งสองตัว
   - `khaoaroi-website` โฟลเดอร์ `web` ที่มีไฟล์ .apk อยู่ใน `downloads` แล้ว อัปโหลดขึ้นเซิร์ฟเวอร์ได้เลย
5. ถ้า push แท็กชื่อขึ้นต้นด้วย `v` (เช่น `v2.0.0`) ไฟล์ .apk จะแนบในหน้า Releases ให้ด้วย

### ทางเลือก B: Android Studio

1. ติดตั้ง Android Studio เวอร์ชันล่าสุด แล้วเลือก **Open** > โฟลเดอร์ `android`
2. รอ Gradle sync จนเสร็จ (ครั้งแรกจะดาวน์โหลด Gradle 8.11.1 และ Android SDK 35 เอง)
3. เมนู **Build > Select Build Variant…** เลือก `customerRelease`
4. เมนู **Build > Generate App Bundles or APKs > Generate APKs**
5. ได้ไฟล์ `android/app/build/outputs/apk/customer/release/app-customer-release.apk` เปลี่ยนชื่อเป็น `khaoaroi-srtc.apk`
6. ทำซ้ำข้อ 3 ถึง 5 กับ `sellerRelease` ได้ `app-seller-release.apk` เปลี่ยนชื่อเป็น `khaoaroi-seller.apk`

ถ้า Android Studio แจ้งเรื่อง Gradle wrapper ให้ไปที่ Settings > Build, Execution, Deployment > Build Tools > Gradle แล้วเลือก Distribution เป็น **Wrapper** (โปรเจกต์ระบุ Gradle 8.11.1 ไว้แล้ว)

### วางไฟล์บนเว็บไซต์

นำไฟล์ทั้งสองไปไว้ที่ `web/downloads/` บนเซิร์ฟเวอร์ ปุ่ม Android บนเว็บไซต์จะดาวน์โหลดได้ทันที และแสดงขนาดไฟล์ให้เอง

## 3. iPhone, iPad และคอมพิวเตอร์

ไฟล์ .apk ใช้ได้เฉพาะ Android อุปกรณ์อื่นติดตั้งจากเว็บไซต์ได้เลย

- **iPhone และ iPad:** เปิด `https://โดเมน/khaoaroi/app/` ด้วย Safari > ปุ่มแชร์ > **เพิ่มไปยังหน้าจอโฮม** (แอปร้านค้าใช้ `/seller/`)
- **คอมพิวเตอร์:** เปิดหน้าเดียวกันด้วย Chrome หรือ Edge > กดไอคอน **ติดตั้ง** ที่ปลายช่องที่อยู่

## 4. ตั้งค่าแอป Android

| ต้องการ | แก้ไฟล์ |
|---|---|
| ชื่อแอป | `android/app/src/customer/res/values/strings.xml` และ `.../seller/...` ค่า `app_name` |
| ให้แอปเปิดเว็บไซต์ของวิทยาลัยแทนไฟล์ในแอป (ได้เวอร์ชันล่าสุดเสมอ ไม่ต้องสร้าง .apk ใหม่) | ค่า `start_url` เช่น `https://food.srtc.ac.th/khaoaroi/app/` และ `.../seller/` |
| ปุ่ม สมัครที่เว็บไซต์ ในแอปพาไปเว็บไซต์ของวิทยาลัย | ค่า `site_url` (ตอนนี้ชี้ไปหน้าดาวน์โหลดบน Claude) |
| สีไอคอน | `colors.xml` ของแต่ละแอป (ข้าวอร่อยสีม่วง แอปร้านค้าสีเขียวหัวเป็ด) |
| เลขเวอร์ชัน | `android/app/build.gradle` ค่า `versionCode` (เพิ่มทีละ 1 ทุกครั้งที่ปล่อย) และ `versionName` |

เมื่อแก้หน้าแอปบนเว็บไซต์แล้ว และยังให้แอปเปิดไฟล์ในตัวเอง ให้คัดลอก `web/app/index.html` ไปทับ `android/app/src/customer/assets/www/index.html` (แอปร้านค้าใช้ `web/seller/index.html` ไปที่ `.../seller/assets/www/index.html`) แล้วสร้าง .apk ใหม่

## 5. กุญแจเซ็นแอป (แนะนำก่อนแจกจริง)

ถ้าไม่ตั้งกุญแจ ไฟล์ .apk จะเซ็นด้วยกุญแจทดสอบของเครื่องที่สร้าง เวอร์ชันใหม่ที่สร้างจากเครื่องอื่นจะติดตั้งทับของเดิมไม่ได้ ต้องถอนแอปก่อน

1. สร้างกุญแจครั้งเดียว (PowerShell, ใช้ keytool ที่มากับ Android Studio)
   ```powershell
   & "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe" -genkeypair -v -keystore srtc.jks -alias khaoaroi -keyalg RSA -keysize 2048 -validity 10000
   [Convert]::ToBase64String([IO.File]::ReadAllBytes("srtc.jks")) | Set-Content srtc.b64
   ```
2. GitHub > Settings > Secrets and variables > Actions > เพิ่ม 4 ค่า
   - `SRTC_KEYSTORE_BASE64` เนื้อหาในไฟล์ `srtc.b64`
   - `SRTC_KEYSTORE_PASSWORD` รหัสของไฟล์กุญแจ
   - `SRTC_KEY_ALIAS` `khaoaroi`
   - `SRTC_KEY_PASSWORD` รหัสของกุญแจ (ปกติตรงกับข้อบน)
3. เก็บ `srtc.jks` และรหัสไว้ให้ดี ทำหายแล้วจะอัปเดตแอปเดิมไม่ได้ และอย่าอัปโหลดไฟล์นี้ขึ้น repository

## 6. ข้อจำกัดของเวอร์ชันนี้ (สำคัญ)

- เว็บไซต์และแอปเวอร์ชันนี้เก็บบัญชี ออเดอร์ สลิป และสถานะร้านไว้ในเครื่องที่ใช้งาน
  - เว็บไซต์กับแอปที่เปิดในเบราว์เซอร์เดียวกัน (รวมหน้าต่าง ลองแอปในเบราว์เซอร์) เห็นข้อมูลชุดเดียวกันทันที
  - แอป Android แต่ละตัว และแต่ละเครื่อง มีข้อมูลของตัวเอง บัญชีที่สมัครบนเว็บไซต์จึงยังเข้าแอป Android ไม่ได้ ให้ใช้บัญชีทดลองไปก่อน
- ให้แม่ค้าส่งสถานะร้านจากมือถือ แล้วลูกค้าทุกคนเห็นบนมือถือของตัวเอง ต้องมีฐานข้อมูลกลาง: เชื่อมกับ backend PHP + MySQL ของโปรเจกต์ `srtc-food` เป็นขั้นต่อไป เมื่อเชื่อมแล้วตั้ง `start_url` ให้แอปเปิดเว็บไซต์จริง
- การแจ้งเตือนในแอปทำงานตอนเปิดแอปอยู่ ยังไม่มีการแจ้งเตือนตอนปิดแอป (ต้องใช้เซิร์ฟเวอร์เช่นกัน)
- QR พร้อมเพย์และสลิปในโหมดทดลองเป็นภาพตัวอย่าง ใช้โอนเงินจริงไม่ได้

## บัญชีทดลอง (รหัส `demo1234` ทุกบัญชี)

| บัญชี | ใช้กับ |
|---|---|
| `student.demo@srtc.ac.th` | เว็บไซต์ และแอปข้าวอร่อย |
| `seller.demo@srtc.ac.th` | แอปร้านค้า (ครัวป้าแดง) และแอปข้าวอร่อย |
| `admin.demo@srtc.ac.th` | หน้าผู้ดูแลระบบบนเว็บไซต์ และแอปร้านค้า (สลับร้านได้) |
