# Foto Ayıkla (Android)

Telefona her gün gelen fotoğrafları (WhatsApp, kamera, ekran görüntüsü, indirilenler) hızlıca
gözden geçirmek için bir Android uygulaması. Her fotoğraf için üç karar var:

| Karar | Ne olur |
|---|---|
| **Çöpe at** | Android'in sistem onayıyla çöp kutusuna taşınır (`MediaStore.createTrashRequest`). Kalıcı silme yok. Onayı iptal edersen hiçbir şey incelendi sayılmaz. |
| **Telefonda sakla** | Orijinal yerinde kalır, fotoğraf incelendi olarak işaretlenir. |
| **Yedeklemeye hazırla** | Orijinal dosya yeniden sıkıştırılmadan `Pictures/Yedeklenecekler` albümüne kopyalanır. Orijinal yerinde kalır. |

Uygulama kendisi hiçbir şeyi buluta yüklemez. Yüklemeyi telefonundaki yedekleme servisi yapar
(uygulamadaki **Yedekleme kurulumu** ekranına bak).

- Kotlin + Jetpack Compose, en düşük Android 11 (API 30), hedef Android 15 (API 35).
- Diller: Türkçe, Almanca, İngilizce. İlk açılışta telefonun dili kullanılır; başka bir dilde
  telefon İngilizce açılır. Ayarlar → Dil: “Sistem dili”, “Türkçe”, “Deutsch”, “English”.
- İzinler: yalnızca fotoğraf okuma (Android 14+'te kısmi erişim desteklenir) ve hatırlatmayı
  açtığında bildirim izni. Root, erişilebilirlik servisi veya tüm dosyalara erişim izni istenmez.

## Nasıl çalışır

Ana ekranda iki satır düğme var:

1. **Tarih:** `Yeni · Bugün · Dün · Tarih seç`. Dokununca o günün fotoğrafları listelenir.
   "Tarih seç"te tek güne ya da ilk ve son güne dokunulur (iki tarih arası). Seçilen tarihte, o gün
   telefona eklenen **veya** o gün çekilmiş bütün fotoğraflar listelenir; daha önce karar verilmiş olanlar da.
   "Yeni" yalnızca karar verilmemiş, kurulumdan sonra eklenenleri gösterir (`DATE_ADDED`).
   “Yeni”, kurulum gününden beri eklenen ve henüz karar verilmemiş her şeyi gösterir; uygulamayı
   birkaç gün açmazsan o günlerin fotoğrafları burada birikir.
2. **Kaynak:** `Tümü 28 · Kamera 9 · WhatsApp 12 · Ekran Görüntüleri 4 · İndirilenler 2 · Diğer 1`.
   Dokununca yalnızca o kaynağın fotoğrafları görünür. Her küçük resmin altında da kaynağı yazar.

Fotoğrafın köşesindeki daireye dokunarak seç, alttaki üç düğmeden birine bas. Fotoğrafın kendisine
dokununca büyür. “Kalanları telefonda sakla” o an ekranda listelenenlerin kalanına uygulanır.

- **Hangi tarih?** Tarih, fotoğrafın telefona eklenme zamanıdır (`DATE_ADDED`), çekim tarihi değil:
  2020'de çekilip bugün WhatsApp'tan kaydedilen bir fotoğraf “Bugün”de görünür.
- **Karar verilenler** listeden çıkar ve Room veritabanında saklanır. Uygulamayı işlem yapmadan
  kapatırsan fotoğraflar beklemede kalır. Liste açıkken gelen yeni fotoğraflar “3 yeni fotoğraf ·
  Göster” bandıyla ayrıca gösterilir.
- **Yedek albümü:** Fiziksel klasör her dilde `Pictures/Yedeklenecekler/`. Yalnızca ekrandaki adı
  çevrilir (de: „Zu sichern“, en: “To back up”). Dil değişince yeni klasör oluşmaz. Albüm
  inceleme listesine hiç girmez. Aynı öğe ikinci kez kopyalanmaz; aynı ada sahip iki farklı
  fotoğraf `IMG.jpg` ve `IMG (2).jpg` olarak saklanır. Yarım kalan kopya silinir, öğe listede kalır
  ve “Tekrar dene” ile yeniden denenebilir. Başarı mesajı “… Yedeklenecekler albümüne eklendi”dir,
  asla “Buluta yedeklendi” değildir.
- **Hatırlatma:** Ayarlar'dan açılır. Seçilen saatte yaklaşık günde bir (WorkManager) çalışır.
  Bekleyen fotoğraf yoksa bildirim gönderilmez.
- **Performans:** Liste 60'lık sayfalarla (Paging 3) yüklenir. Izgarada MediaStore küçük resimleri
  (`loadThumbnail`) kullanılır. Ekran boyutundaki büyük görsel yalnızca fotoğrafa dokununca açılır.

## Derleme

Gerekenler: JDK 17+ ve Android SDK (platform 35, build-tools 35). `local.properties` içinde
`sdk.dir=...` olmalı veya `ANDROID_HOME` ayarlanmalı.

```bash
./gradlew assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`

APK, depodaki `keystore/debug.keystore` ile imzalanır. Böylece sonraki derlemeler telefondaki
uygulamanın üzerine güncelleme olarak kurulur. Bu yalnızca bir debug anahtarıdır; mağazada
yayın için kullanma.

Testler ve ekran görüntüleri:

```bash
./gradlew testDebugUnitTest
```

```bash
./gradlew recordRoborazziDebug
```

Görüntüler `app/build/outputs/roborazzi/` klasörüne yazılır.

## Samsung Galaxy telefona kurulum

1. `app-debug.apk` dosyasını telefona aktar (sohbetten indirerek, Google Drive ile veya USB
   kablosuyla `Download` klasörüne kopyalayarak).
2. One UI 6 ve üzerinde **Otomatik Engelleyici** açıksa APK kurulamaz. Geçici olarak kapat:
   Ayarlar → Güvenlik ve gizlilik → Otomatik Engelleyici. Kurulumdan sonra yeniden açabilirsin.
3. **Dosyalarım** uygulamasında APK'ya dokun. İstenirse bu uygulamaya “Bilinmeyen uygulamaları
   yükle” izni ver (Ayarlar → Uygulamalar → ⋮ → Özel erişim → Bilinmeyen uygulamaları yükle).
4. Google Play Protect uyarı verirse “Daha fazla ayrıntı” → “Yine de yükle”yi seç.
5. Uygulamayı aç (adı Türkçe telefonda **Foto Ayıkla**). Fotoğraf erişimine izin ver.
6. İsteğe bağlı: Hatırlatmaların gecikmemesi için Ayarlar → Pil → Arka plan kullanım sınırları
   bölümünde uygulamayı “Asla uyuyan uygulamalar”a ekle.

Bilgisayardan USB hata ayıklama ile de kurulabilir:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## İlk kullanım: iki fotoğraflık kontrol

Yedekleme kurulumu ekranı (sağ üstteki bulut simgesi) bu adımları gösterir:

1. Kamerayla iki yeni fotoğraf çek.
2. Uygulamada birincisini **Telefonda sakla**, ikincisini **Yedeklemeye hazırla** olarak işaretle.
3. Yedekleme servisinde yalnızca `Yedeklenecekler` klasörünün eşitlenmesini aç (Google Fotoğraflar:
   Fotoğraflar ayarları → Yedekleme → Cihaz klasörlerini yedekle).
4. Wi‑Fi'a bağlan ve yedekleme uygulaması “Yedekleme tamamlandı” diyene kadar bekle.
5. Bilgisayarda servisin web sitesini aç (örneğin `photos.google.com` veya `onedrive.live.com`)
   ve telefondaki hesapla giriş yap.
6. En yeni fotoğraflara bak: **yalnızca ikinci fotoğraf, tam bir kez** görünmeli.
   - Birinci fotoğraf da görünüyorsa bir kaynak albüm (çoğunlukla Kamera) hâlâ otomatik
     yedekleniyor. Google Fotoğraflar'ın birçok sürümünde yedekleme açıkken Kamera klasörü her
     zaman yedeklenir; o durumda yalnızca bu albümü yedeklemek mümkün değildir.
   - İkinci fotoğraf yoksa albüm eşitlemesi henüz açık değil veya yükleme bitmedi.

## Yapılan doğrulamalar

Bu ortamda emülatör (KVM) olmadığı için doğrulama JVM üzerinde Robolectric ile yapıldı.
`./gradlew testDebugUnitTest`: **95 test, 0 hata**.

- `ReviewScenariosTest` (15, tarih aralığı ve çekim tarihine göre bulma dahil; tarih seçince o günün fotoğraflarının kaynaklarıyla listelenmesi dahil): gerçek MediaStore sütun adlarıyla kurulmuş bir SQLite tablosunda
  uygulamanın gerçek sorgu, karar ve yedekleme mantığı çalıştırılır:
  - İlk kurulumda 2000 eski fotoğraf listeye girmiyor, yalnızca bugünküler var.
  - 2020 çekim tarihli, bugün kaydedilen WhatsApp fotoğrafı bugün listede.
  - Üç gün açılmayınca o günlerin fotoğrafları birikiyor, işlem yapmadan kapatmak bir şey değiştirmiyor.
  - Kısmi erişimde yalnızca seçilen fotoğraflar listede.
  - Çöp onayı iptal edilince hiçbir fotoğraf incelendi sayılmıyor; onaylanınca yalnızca gerçekten
    çöpe gidenler kaydediliyor.
  - Aynı fotoğraf iki kez hazırlanınca tek kopya oluşuyor; aynı adlı iki farklı fotoğraf ayrı
    adlarla saklanıyor; albümdeki dosyalar listeye girmiyor; başarısız kopya listede kalıyor ve
    yeniden denenebiliyor.
  - “Kalanları sakla” yalnızca açık gruba uygulanıyor, o sırada gelen fotoğraf bekliyor.
- `AppFlowTest`: gerçek `MainActivity`, Türkçe telefonda tek sayfalık ilk açılış → izin →
  inceleme ekranı → tarih düğmesi → ayarlar.
- `LanguageSwitchTest` (Android 11 ve 12L): Türkçe telefonda Deutsch ve English seçilince ekran
  hemen değişiyor, yeniden açılışta dil korunuyor, inceleme ayarları değişmiyor, “Sistem dili”
  telefonun diline dönüyor.
- `LocalizationTest`: üç dilin tamamlığı, çoğul metinler, desteklenmeyen dilde İngilizce.
- `ScreenshotTest` (50): ilk açılış, ana ekran, çoklu seçim, büyük görüntü ve yedekleme rehberi; tr/de/en,
  320 dp ve 360 dp genişlik, yazı boyutu 1.0 ve 1.3. Test, kesilen (üç noktalı) veya kelimenin
  ortasından bölünen her metinde başarısız olur. Örnek görüntüler: `docs/screenshots/`.

## Fiziksel telefonda denenmemiş davranışlar

Aşağıdakiler kodda var ama gerçek bir Samsung telefonda denenmedi:

- Gerçek MediaStore sorguları (Samsung'un WhatsApp, ekran görüntüsü ve indirme klasör yolları),
  `loadThumbnail` ile küçük resimler, iki parmakla yakınlaştırma.
- Sistem çöp onay penceresi ve çöpe atılanların Samsung Galeri'nin Çöp kutusunda görünüp görünmediği.
- Android 14 kısmi erişim seçicisi ve “Seçimi genişlet”.
- `Pictures/Yedeklenecekler` albümüne gerçek kopyalama ve Google Fotoğraflar / OneDrive'ın bu
  klasörü listelemesi.
- Hatırlatmanın zamanlaması (WorkManager; Samsung pil optimizasyonu geciktirebilir).
- Android 13+ cihazlarda dil değişikliğinin sistem tarafından uygulanması (testler Android 11/12L'de).
- Ekran görüntüleri Roboto yazı tipiyle üretildi; Samsung'un yazı tipi biraz daha geniş olabilir.
  Bu yüzden 1.3 yazı boyutu da test edildi ve karar düğmeleri gerektiğinde metni birlikte küçültür.
