# Galaxy Capture Tools

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/GalaxyCaptureTools?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/GalaxyCaptureTools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/GalaxyCaptureTools/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/GalaxyCaptureTools?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · [Español](README.es.md)

Galaxy Capture Tools, stok Android ve Samsung cihazlarda ekran kaydı ile ekran görüntüsü özelliklerini genişleten deneysel bir Vector modülüdür.

Android 15 (API 35) ve üzeri · Yalnızca 64 bit ARM (`arm64-v8a`) · En güncel imzalı sürüm APK’larına [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) veya [GitHub Releases](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases) üzerinden ulaşabilirsiniz.

## Özellikler

### Kayıt Alanı ve Döndürme

- Başlangıç video boyutlarını korur ve siyah şeritleri azaltmak için cihaz döndükçe görüntüyü 90° döndürür.
- 180° döndürmeyi yoksayma ayarı siyah şerit düzeltmesinden bağımsızdır.
- Samsung’un **Kaydedilecek alan** ekranından son uygulamalar, tam liste ve arama içeren özel seçiciyle uygulama veya pencere seçebilirsiniz.
- İsteğe bağlı olarak kaydı seçili ana pencereye kilitleyebilirsiniz.

### Ses

- Bir uygulamayı kaydederken yalnızca o uygulamanın sesini veya tüm cihazın sesini seçebilirsiniz.
- Hem stok Android hem Samsung kaydedicisinde arama sesini dâhili sese ekleyebilirsiniz (varsayılan kapalı).
- Medya ve mikrofonu birlikte kaydedebilir, hoparlör kullanımında mikrofona öncelik verebilir ve Samsung Capture kayıt ses düzeyini ayarlayabilirsiniz.

### Kontroller ve Ekran Görüntüleri

- Kayıt araç çubuğunu, geri sayımı ve sağdaki yinelenen yansıtma simgesini bağımsız ayarlayın.
- Samsung kayıt göstergesini sağa taşıyın ve dokunarak kaydı durdurmaya devam edin (dikey mod için, varsayılan kapalı).
- Döndürme sırasındaki kayıtlarda ve art arda ekran görüntülerinde kontrol arayüzünün görünmesini azaltır.
- Ekran görüntüsü ve ekran kaydı kısıtlama kaldırmayı ayrı ayrı ayarlayabilirsiniz (ikisi de varsayılan kapalı).
- Oyunlarda ekran görüntüsü araç çubuğunu gizleyin veya çekim sonrası otomatik analizi atlayın.
- **Kaydetme sonrası ekran görüntüsü analizini %10 CPU ile sınırla** (root gerekir): Samsung’un kaydetme sonrası analiz sürecini tüm çekirdek toplam CPU süresinin %10’u ile sınırlar; sürekli alt kabuk (subshell) başlatmadan güç tasarruflu geri çekilme izlemesi kullanır.
- Samsung Capture veya SystemUI ekran görüntüsü sürecini bellekte hazır bekleterek başlangıç gecikmesini azaltır (ek RAM kullanır) ve araç çubuğu kapandıktan sonra DexKit ile belirlenen GPU/grafik önbellek temizliğini otomatik çalıştırabilir.
- Değişiklikler Samsung Capture’ın **Özel ayarlar** bölümüyle senkronize edilir.

v0.4.15’ten itibaren yakalama kontrollerinin cam efekti [Galaxy Glass Tools](https://github.com/OneUI-Mods/GalaxyGlassTools) tarafından yönetilir ve önceki ayarları bir kez aktarır.

## Gereksinimler

Kurulum için Android 15 (minSdk 35) veya üzeri çalışan 64 bit ARM (`arm64-v8a`) cihaz gerekir; hedef SDK Android 17’dir (targetSdk 37). Modül için desteklenen bir root ortamı ve libxposed API 102 destekli Vector gerekir.

- **Android 15 ve 16 Galaxy cihazlar**: uyumlu Samsung Capture sürümlerinde oyun içi araç çubuğunu gizleme ve otomatik analizi atlama desteklenir; Android 16’da iç yapı uyuşuyorsa ekran kaydı özellikleri de çalışır.
- **Android 17 / One UI 9 ve üzeri Galaxy cihazlar**: sabit model listesi olmadan SystemUI, Samsung Capture ve sistem çerçevesindeki yapıları özellik bazında dinamik olarak eşleştirir. Ayrıntılar için [Android 17 uyumluluk notlarına (Japonca)](compatibility/android17.md) bakın.

## Kurulum ve Kullanım

1. [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) veya [GitHub Releases](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases) üzerinden imzalı sürüm APK’sını yükleyin.
2. Vector’da modülü etkinleştirin ve Android Sistemi, SystemUI ile Samsung Capture’ı seçin (Android 15/16’da yalnızca ekran görüntüsü için Samsung Capture yeterlidir).
3. Modülü sistem çerçevesine ilk kez yüklerken yumuşak yeniden başlatma yapın.
4. Uygulamadaki ana anahtarı açıp istediğiniz özellikleri seçin; ayarlar sonraki kayıt veya ekran görüntüsünde geçerli olur.

Samsung Ayarlar’da **Gelişmiş özellikler → Ekran görüntüleri ve ekran kaydedici → Özel ayarlar** yolundan da erişilebilir.

### Sekmeler ve Görünüm

- **Ortak**, **Galaxy**, **Durum** ve **Hakkında** sekmeleri bulunur (yalnızca ekran görüntüsü modunda Ortak ve otomatik başlatma gizlenir).
- Material 3 açık/koyu tema, **Material You** dinamik renkleri ve tam ekran arama/kopyalama destekli **Açık kaynak lisansları** sunar.

## Desteklenen Diller

Uygulama aşağıdaki 10 dili tam olarak destekler. Android 13 ve sonrasında Android’in uygulama başına dil ayarlarından (**Ayarlar → Uygulamalar → Galaxy Capture Tools → Dil**) uygulama dilini bağımsız olarak seçebilirsiniz.

- İngilizce (`en`)
- Japonca (`ja`)
- Korece (`ko`)
- Basitleştirilmiş Çince (`zh-CN`)
- Geleneksel Çince (`zh-TW`)
- Rusça (`ru`)
- Portekizce (Brezilya) (`pt-BR`)
- Endonezce (`id`)
- Türkçe (`tr`)
- İspanyolca (`es`)

## Otomatik Başlatma, İlk Kilit Açma ve Uyumluluk

- **Açılışta otomatik başlat** varsayılan olarak açıktır ve yalnızca seçili özellikleri geri yükler.
- Ayarlara ve analiz önbelleğine bağlı kancalar, açılış sonrası **ilk kilit açmayı** sistem bildirimiyle bekler; yoklama veya ek arka plan servisi kullanmaz.
- Hedef bir uygulama güncellendiğinde Galaxy Capture Tools’u bir kez açıp hazırlığın bitmesini bekleyin, ardından hedef uygulamayı yeniden açın. DexKit 2.3.1 hedefleri dinamik olarak bulur ve uygulama başına önbelleğe alır.

## Kararlılık, Performans ve Sınırlamalar

- DexKit keşfi, çökme koruması (HostGuard / CrashGuard), SystemUI ana iş parçacığı yolları, ses/kayıt geri dönüşleri ve ekran görüntüsü CPU sınırı izlemesi optimize edilmiştir.
- Sürüm APK’sı yalnızca `arm64-v8a` ve 10 desteklenen dili içerir; R8 küçültme, gereksiz meta veri temizliği ve V2/V3 imzalama kullanır.
- Döndürme düzeltmesi Samsung’un **Ekranın bir kısmı** modunda uygulanmaz; bazı DRM korumalı içerikler kısıtlama kaldırılsa bile siyah görünebilir.
- Arama sesi kaydı deneyseldir; hücresel aramalar, Bluetooth veya özel uygulama ses yolları kaydedilemeyebilir.

## Devre Dışı Bırakma ve Çökme Koruması

Ana anahtarı kapatmak ayarları koruyarak tüm uzantıları durdurur; tamamen kapatmak için Vector’da devre dışı bırakıp hedef süreçleri yeniden yükleyin. Tekrarlayan çökmelerde HostGuard kancaları askıya alır; sorunu giderip **Durum → Çökme korumasını sıfırla** seçeneğini kullanın ve yumuşak yeniden başlatma yapın.

## Geliştirme ve Lisans

Derleme, mimari ve doğrulama için [geliştirici kılavuzuna (Japonca)](development.md) ve [derleme ortamına](build-environment.md) bakın. Sorunları [Issues](https://github.com/OneUI-Mods/GalaxyCaptureTools/issues) üzerinden cihaz modeli, sürümler ve yeniden oluşturma adımlarıyla bildirin.

Uygulama [MIT License](../LICENSE) altında sunulur. Resmî bir Samsung uygulaması değildir.

[OneUI Mods uygulama kataloğu](https://github.com/OneUI-Mods)

## Geliştirmeye destek olun

Bu projeyi yararlı bulduysanız çalışmalarıma [GitHub Sponsors](https://github.com/sponsors/ryuya0124) üzerinden destek olabilirsiniz.

[![Geliştirmeye destek olun](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
