# TudyRTP

Overworld, Nether ve End dünyalarında asenkron chunk yüklemeli, yetki bazlı bekleme süreli güvenli rastgele ışınlanma eklentisi.

## Öne Çıkan Özellikler

- Bulunulan dünyada (Dünya, Nether, End) asenkron chunk yükleyerek lag yaratmadan güvenli nokta bulma
- Yetki bazlı ışınlanma gecikmesi (`tudyrtp.delay.<sn>`) ve hareketle iptal koruması
- Dünya bazlı minimum/maksimum yarıçap ve bekleme süresi (cooldown) ayarları
- Esnek `messages.yml` (CHAT / ACTIONBAR / TITLE) desteği

## Komutlar

| Komut | Türkçe Alias | Açıklama |
| :--- | :--- | :--- |
| `/rtp` | `/wild, /rastgele` | Bulunduğun dünyada rastgele güvenli bir konuma ışınlar |
| `/tudyrtp reload` | `—` | Yapılandırma ve mesaj dosyalarını yeniler |

## Yetkiler (Permissions)

| Yetki | Varsayılan | Açıklama |
| :--- | :---: | :--- |
| `tudyrtp.admin` | `op` | Eklenti yapılandırmasını yenileme yetkisi |
| `tudyrtp.delay.<sn>` | `—` | Işınlanma bekleme süresini saniye cinsinden belirler |
| `tudyrtp.bypass.warmup` | `op` | Işınlanma bekleme süresini atlar |
| `tudyrtp.bypass.cooldown` | `op` | Tekrar kullanım bekleme süresini atlar |

## Kurulum

### Gereksinimler
- Paper 26.4.1+ & Java 25

### Adımlar
1. En güncel `TudyRTP-1.0.jar` dosyasını [Releases](https://github.com/TudyProjects/TudyRTP/releases/latest) sayfasından indirin.
2. İndirdiğiniz `.jar` dosyasını sunucunuzun `plugins/` klasörüne atın.
3. Sunucuyu başlatın; `plugins/TudyRTP/` altında yapılandırma ve veri dosyaları otomatik oluşturulur.
4. `config.yml` üzerinden ayarları ve isteğe bağlı `auto-update: true` otomatik güncelleme seçeneğini düzenleyin.

---
**Geliştirici:** `tudy314` · **Seri:** [TudyProjects](https://github.com/TudyProjects)
