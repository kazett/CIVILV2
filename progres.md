# PROGRESS LOG - CIVILIZATIONV2 (CIVILIZATIONV2 by kazet)

## Spec V2 (dari permintaan, berlaku lintas tahap)
- `/civil start`: semua pemain online dipindah ke `civil_world` titik tengah, border tengah 50 (hanya titik kumpul), PvP mati, difficulty NORMAL. Pemain offline / telat join otomatis masuk ke titik tengah saat login.
- Awal game belum ada tim. Pemain bikin tim sendiri (`/create team <nama>`, pembuat = raja), raja invite/kick via `/team`. Maks 4 orang per tim (termasuk raja). Jumlah tim bebas.
- Setelah raja ready, plugin generate box tim (150x150, jarak antar box 100, jarak 100 dari border tengah) dan tim di-tp ke box.
- Border utama 1500 -> 2000. Chat lokal 20 -> 30 blok.
- Buat/join/invite/kick tim hanya FASE 0. FASE 1: border tengah dihapus, pemain tanpa tim jadi spectator (tetap di civil world, titik tengah, tidak bisa bikin/join tim). Setelah FASE 0 hanya admin yang bisa memasukkan pemain ke tim.
- `/listteam`: semua pemain lihat daftar tim + anggota online/offline. Admin dapat fitur bubarin tim + add member ke tim mana pun (FASE 0, 1, 2).
- Fitur/syntax lama yang tidak kepakai atau bentrok DIHAPUS.
- Jawaban user: ukuran box 150, jarak antar box 100; spectator telat join tetap titik tengah; admin /listteam di semua fase.
- Asumsi (belum dikonfirmasi): "border 50" = sisi persegi 50 (+-25), konsisten dengan "border 1500/2000" yang juga ukuran sisi. Jarak "100 dari border tengah" = sisi terdekat box 100 blok dari tepi border tengah.

## Rencana tahap
- [x] **Tahap 1**: fondasi (rename, tim dinamis, buang legacy, start = kumpul di tengah).
- [x] **Tahap 2**: `/create team <nama>`, `/team invite|kick|accept|deny|leave|ready` (maks 4, FASE 0 saja), raja = pembuat (quest Raja otomatis).
- [x] **Tahap 3**: generator box dinamis (150, jarak 100), tp saat ready, border per-tim, respawn ke box, chest loot menghindari box. (+ menu tim ramah Bedrock/HP)
- [x] **Tahap 4**: aturan join/spectator FASE 1-2 yang tersisa, gate quest N tim, audit.
- [x] **Tahap 5**: `/listteam` + GUI admin (bubarin tim, add member, eliminasi pemain).

## Tahap 1 (2.0.0)
- Rename: plugin `CivilizationV2`, main class `CivilizationV2`, artifact `CivilizationV2-<ver>.jar`, folder data `plugins/CivilizationV2/` (data.yml V1 TIDAK dibaca; struktur baru).
- Model: `TeamId` enum 4 tim diganti `GameStateManager.Team` dinamis (id, name, king, members, quest). `data.yml` menyimpan `teams.<id>.*`.
- DIHAPUS (lama/bentrok): pembagian random 4 tim, syarat kelipatan 4, HOST MAIN, MODE TES + Panel TES, GUI late-join, vote `/raja` (+ tab-complete, cancel vote saat quit), rename team 1x oleh raja, rescue FASE 0, box tetap 4 + spawn/border/clamp per box, pasangan pemain khusus (`PAIRED_PLAYER_*`), difficulty HARD.
- Baru: `WorldAndBorderManager` border tengah 50 per-pemain (visual) + penjagaan `PlayerMoveEvent`/`PlayerTeleportEvent`/tick `enforce` di FASE 0; `safeCenter()`/`centerSpawn()`; border utama 2000 (overworld + nether); difficulty NORMAL; chat lokal 30 blok.
- `/civil start|fase1|fase2|reset` (+ tab-complete); `/civil` tanpa argumen = GUI (START saat IDLE, panel fase/reset saat aktif).
- FASE 0: pemain tanpa tim SURVIVAL di titik tengah. FASE 1: border tengah dilepas, pemain tanpa tim online di world game jadi SPECTATOR; yang login belakangan juga SPECTATOR di titik tengah. Respawn FASE 0 selalu ke titik tengah.
- Gerbang FASE 1: ditolak kalau belum ada tim atau ada tim yang quest-nya belum 5/5. Quest Raja dianggap selesai kalau `team.king != null` (diisi Tahap 2).
- Sementara belum ada (kembali di tahap berikut): pembuatan tim (T2), box tim (T3), daftar pemain + eliminasi manual admin (T5). `PhaseListener#eliminate` dipertahankan untuk dipakai T5.
- Verifikasi: kompilasi `javac -Xlint:all` JDK 21 terhadap stub API buatan sendiri lolos tanpa error/warning; grep sisa `TeamId/testMode/hostPlays/safeSpawn/CivilizationPlugin` kosong; cek import tak terpakai bersih. Belum dikompilasi dengan paper-api asli dan belum dites di server.

## Tahap 2 (2.0.1)
- `/create team <nama>` (`TeamCommand`): hanya FASE 0, di world game, belum punya tim. Nama 1-16 karakter (huruf, angka, spasi, `_`, `-`), unik tanpa peduli huruf besar/kecil. Pembuat = raja + anggota pertama, quest Raja langsung selesai (`QuestManager#kingChosen`), nether star + glow lewat `kingUpkeep` yang sudah ada.
- `/team` (= `/team info`): nama, jumlah/4, SIAP, anggota online/offline + tanda Raja.
- Raja: `invite <pemain>` (online, belum punya tim, tim belum 4; undangan berlaku 60 detik, disimpan di memori), `kick <pemain>` (bukan raja), `ready` (sekali; efek box di Tahap 3, field `ready` tersimpan di data.yml).
- Anggota: `accept [tim]`, `deny [tim]` (tanpa nama kalau cuma 1 undangan), `leave` (raja tidak bisa leave, harus dibubarkan admin: Tahap 5, supaya tidak bisa farming nether star lewat buat/bubar tim).
- Semua perubahan tim ditolak di luar FASE 0. Maks 4 anggota termasuk raja. Tab-complete subcommand, pemain, tim undangan.
- `GameStateManager`: `addTeam`, `findTeam`, `Team.ready` (save/load).
- Verifikasi: `javac -Xlint:all` terhadap stub lolos bersih, grep sisa istilah lama kosong, import tak terpakai bersih. Belum dites di server.

## Tahap 3 (2.0.2) + ramah Bedrock/HP
- Prinsip: SEMUA aksi tim bisa tanpa klik teks chat, tanpa tab-complete, tanpa klik kanan/shift (Bedrock via Geyser tidak mendukungnya). Aksi berbahaya = klik 2x di GUI (5 detik).
- `TeamGui` (baru): `/team` tanpa argumen = menu inventory. Belum punya tim: tombol BUAT TIM (info `/create team <nama>`) + daftar undangan dengan tombol TERIMA/TOLAK. Anggota: daftar anggota; raja: UNDANG PEMAIN (pilih dari daftar online, tidak perlu ngetik nama/awalan "."), klik 2x anggota = kick, SIAP (2x), anggota biasa: KELUAR TIM (2x). Menu undangan terbuka sendiri saat kamu diundang (kalau tidak sedang buka inventory lain) + pesan action bar.
- `/team invite` tanpa nama = buka daftar pemain. Nama longgar: abaikan huruf besar/kecil dan awalan ".", awalan nama unik juga diterima. `/team accept` tanpa nama = langsung terima kalau cuma 1 undangan. Perintah teks lama tetap ada.
- Anggota DIKUNCI setelah raja menekan SIAP (invite/accept/kick/leave ditolak). Ini asumsi saya, bukan dari spec: mencegah anggota di box ditendang/ditambah di tengah jalan.
- `BoxLayout` (baru): grid pitch 250 (box 150 + jarak 100 antar box), ring 1 = 8 slot, ring 2 = 16 slot, maks 24 tim. Slot dipesan urutan tim menekan SIAP. Jarak sisi terdekat box ke tepi border tengah = 150 (bukan tepat 100) karena jarak antar box harus tepat 100.
- Tombol SIAP: slot dipesan, chunk sekitar pusat box dimuat async (tidak freeze), titik spawn aman terdekat dari pusat dicari, semua anggota online di-tp, border per-pemain = box 150. Anggota offline di-tp ke box saat login. Setelah restart, box yang belum selesai disiapkan diulang (`resumeBoxes`).
- Penjagaan box memakai mekanisme yang sama dengan titik tengah (`PlayerMoveEvent`, `PlayerTeleportEvent`, tick `enforce`) sehingga pearl/kendaraan tidak menembus. Karena Bedrock tidak menampilkan border per-pemain, pemain yang tertahan dapat pesan action bar "Batas area!" (maks tiap 2 detik).
- Respawn FASE 0/1/2 tanpa bed = spawn box tim (tim tanpa box / pemain tanpa tim = titik tengah). Eliminasi FASE 2 tetap ke titik tengah sebagai spectator.
- `LootChests`: zona bebas chest = seluruh area box (ZONE_HALF 575) + 100, jadi chest tidak pernah jatuh di box mana pun.
- Verifikasi: sintaks seluruh file lolos parse `javac` JDK 21. Belum dikompilasi dengan paper-api asli dan belum dites di server.

## Tahap 4 (2.0.3)
- Gerbang FASE 1 sekarang cek 2 hal berurutan: semua tim SIAP (box jadi), lalu semua tim quest 5/5. Jumlah tim dinamis (N tim), tidak ada angka tetap. Pesan penolakan menyebut nama tim yang belum memenuhi.
- Tombol FASE 1 di panel admin menampilkan jumlah pemain tanpa tim yang akan jadi spectator.
- Audit aturan join/spectator (tanpa perubahan kode, sudah benar): FASE 1+ pemain tanpa tim = SPECTATOR di titik tengah (juga yang login telat atau baru masuk dari lobby); buat/join/invite/kick/leave tim ditolak di luar FASE 0 (`requireFase0`); eliminasi FASE 2 = spectator juga saat relog; quest mob/enchant/barang hanya dihitung FASE 0.
- Versi pom 2.0.3 (T3 = 2.0.2 lupa di-bump).
- Verifikasi: sintaks lolos parse javac JDK 21; belum dikompilasi dengan paper-api asli dan belum dites di server.

## Tahap 5 (2.0.4)
- `/listteam` (`ListTeamGui`): semua pemain, semua fase aktif, melihat daftar tim di inventory GUI (raja, jumlah/4, SIAP, anggota Online/Offline/Tereliminasi). Hanya klik kiri biasa, aman untuk Bedrock/HP.
- Admin (`civilization.admin`) klik tim -> kelola: TAMBAH MEMBER (pilih pemain online tanpa tim, maks 4), BUBARKAN TIM (klik 2x), eliminasi anggota (klik 2x, hanya FASE 2 karena memakai `PhaseListener#eliminate`). Berlaku di FASE 0, 1, 2.
- Bubarkan tim: tim dihapus, status eliminasi anggota dibersihkan, glow raja dilepas. FASE 0: anggota online di-tp ke titik tengah + border tengah. FASE 1-2: anggota online jadi SPECTATOR. Anggota offline diperbaiki saat login (FASE 0 balik ke tengah, glow dibersihkan, FASE 1+ spectator). Di FASE 2, sisa tim <= 1 langsung menentukan pemenang (`recheckWinner`).
- Tambah member: pemain dipulihkan ke SURVIVAL kalau spectator, di-tp ke box tim (atau titik tengah kalau box belum ada), border disesuaikan. Admin boleh menambah ke tim yang sudah SIAP.
- Raja yang dibubarkan boleh bikin tim baru selama masih FASE 0.
- Verifikasi: sintaks lolos parse javac JDK 21; belum dikompilasi dengan paper-api asli dan belum dites di server.

## Tahap 5.1 (2.0.5) - revisi aturan dari Kazett
- Admin (`civilization.admin`) tidak dikurung: bebas di titik tengah, box mana pun, tanpa border visual, gamemode tidak disentuh.
- Titik tengah = mode ADVENTURE untuk semua pemain biasa (termasuk yang telat join). Setelah tim punya box dan di-tp = SURVIVAL. Keluar/di-kick/tim dibubarkan di FASE 0 = balik ke tengah + ADVENTURE. Saat game berakhir/reset semua yang di-adventure-kan plugin dipulihkan ke SURVIVAL (juga yang offline, `adventure` di data.yml).
- Tombol SIAP dihapus: `/create team <nama>` langsung memesan slot dan membuat box (1 orang cukup), raja di-tp ke box. Anggota yang diundang/di-add langsung di-tp ke box. Anggota TIDAK dikunci lagi (invite/kick/leave bebas selama FASE 0). Kalau penyiapan box gagal 3x, raja pakai `/team ready` untuk mencoba lagi.
- Box = radius 150 (sisi 300). Border utama tetap 2000 (+-1000). Jarak tepi border tengah ke tepi box terdekat = 150; jarak antar box minimal 100 ke segala arah. 4 box pertama di diagonal (+-325,+-325), berikutnya (+-725,0),(0,+-725), lalu (+-725,+-400), (+-725,+-800). Kapasitas 16 tim (create ditolak kalau penuh). Semua dicek dengan skrip: 0 pelanggaran jarak, semua di dalam border.
- Layout "jarak 150 ke tengah + 100 antar box di 8 arah" tidak mungkin (box sumbu E dan N bersentuhan di sudut), jadi box sumbu ditaruh lebih jauh.
- Chest loot menghindari titik tengah dan tiap slot box (margin 100).
- Verifikasi: javac JDK 21 tanpa error syntax, tidak ada simbol project yang hilang (sisa error hanya API Paper/Bukkit). Belum dites di server.

## Tahap 5.2 (2.0.6) - revisi aturan dari Kazett
- Keluar tim (`/team leave`, tombol KELUAR TIM), di-kick raja, atau tim dibubarkan admin di FASE 0: semua barang hangus (inventory, armor, offhand, ender chest, XP), balik ke titik tengah + ADVENTURE + border tengah. Anggota offline ditandai `wipe` di data.yml dan dihanguskan saat login berikutnya (lalu dipindah ke tengah). Raja tetap tidak bisa leave/kick; hanya admin yang bisa membubarkan tim.
- Pemain tanpa tim (termasuk login telat): FASE 0 = tengah + ADVENTURE; FASE 1 = SPECTATOR (border tengah sudah dilepas); FASE 2 = SPECTATOR juga (direvisi di 5.3, sebelumnya survival di tengah). Yang tereliminasi di FASE 2 tetap spectator.
- Bubarkan tim: FASE 0 barang hangus + balik tengah; FASE 1 anggota hidup jadi spectator; FASE 2 anggota hidup tetap survival di tempat, yang tereliminasi tetap spectator (status eliminasi tidak dihapus lagi).
- Ukuran box dikoreksi: 150x150 (`BOX_HALF` 75), bukan sisi 300 seperti di 5.1. Posisi slot dihitung ulang dari konstanta; dicek skrip: 0 pelanggaran jarak (100 antar box, 150 dari border tengah, semua di dalam border 2000).
- Verifikasi: kompilasi `javac -Xlint:all` JDK 21 terhadap source Paper API branch ver/1.21.11 asli (bukan stub): 0 error, 0 warning di semua file project; error yang tersisa hanya di file Paper sendiri karena dependensi pihak ketiga (bungee/joml) tidak ada. Belum dites di server.

## Tahap 5.3 (2.0.7) - revisi aturan dari Kazett (penyederhanaan FASE 2 + batas admin)
- FASE 2 SAMA dengan FASE 1 untuk pemain tanpa tim: tetap SPECTATOR (yang sudah spectator tidak diubah, yang login telat/offline jadi spectator saat login). Logika "spectator jadi survival + tp ke tengah di awal FASE 2" (`survivalUnteamed`) DIHAPUS. Pemain tanpa tim baru main kalau admin memasukkan ke tim (tp ke box, survival).
- Bubarkan tim di FASE 1 dan FASE 2: anggota hidup jadi SPECTATOR (sebelumnya FASE 2 tetap survival; diubah supaya konsisten dengan aturan "tanpa tim = spectator" dan tidak berubah sendiri saat relog).
- Batas anggota: normal (invite/accept) maks 4 (`MAX_MEMBERS`); admin lewat `/listteam` -> TAMBAH MEMBER boleh memaksa sampai 6 (`MAX_MEMBERS_ADMIN`). Tampilan jumlah memakai `TeamCommand.count()`, mis. "5/4 (+admin)". Raja tetap tidak bisa invite kalau anggota sudah >= 4.
- Verifikasi: javac JDK 21 (modul jdk.compiler) tanpa Paper API: tidak ada syntax error; diff error vs versi 2.0.6 hanya berkurang (kode yang dihapus), tidak ada simbol project baru yang hilang. Keseimbangan kurung/kurawal semua file 0, tidak ada import tak terpakai. Belum dites di server.

## Tahap 5.4 (2.0.8) - bugfix dari tes server (login, box laut, timeout)
- **/login memindahkan pemain balik ke world awal**: plugin login (AuthMe) memindahkan pemain ke lokasi simpanan/spawn SETELAH `/login`, menimpa tp `restoreOnJoin` yang jalan 1 tick setelah join (saat pemain belum login). `PhaseListener#hookAuthMe` mendengar `fr.xephi.authme.events.LoginEvent` lewat reflection (tanpa dependency compile, `registerEvent` MONITOR), lalu 3 tick kemudian memanggil `restoreOnJoin` lagi. `plugin.yml` softdepend + `AuthMe`; dipanggil dari `CivilizationV2#onEnable`. Log `[AUTH]` di `debug.yml`.
- **Box tim jatuh di laut**: sebelumnya hanya titik tengah (0,0) yang divalidasi saat generate seed, box (+-250 dst) tidak pernah dicek; kalau `standAt` tidak ketemu daratan dipakai fallback di atas air. Sekarang:
  - `evaluate(world, pusat)` menilai terrain (sampel tiap 4 blok, radius `EVAL_RADIUS` 24): air <= 20%, selisih tinggi <= 24, pohon >= 6 kolom.
  - START: 4 slot diagonal pertama dinilai, seed ditolak kalau < 3 yang bagus (berhenti dini kalau mustahil). `MAX_ATTEMPTS` 12 -> 4; kalau 4x gagal, START dibatalkan ("Gagal membuat world yang layak. Coba START lagi.") bukan menerima seed jelek.
  - `/create team` -> `prepareBox` -> `pickSlot`: slot tim dicek, kalau jelek pindah ke slot kosong lain yang bagus (semua slot kosong jadi kandidat). Hasil penilaian slot 0-3 disimpan di `slotQuality` saat START supaya `/create` tidak memuat chunk lagi.
  - Slot 4-15 dinilai di background (`prefetchSlots`, satu slot per ~1 detik, async) begitu world siap (juga saat resume), hasil masuk `slotQuality`. Batas tim = 16 (kapasitas slot `BoxLayout`), bukan 4; angka 4 hanya jumlah slot yang jadi syarat seed.
  - Setelah slot dipilih: cari tempat berdiri radius 40, lalu radius 70, terakhir platform grass 7x7 di pusat box (`buildPlatform`) sebagai pilihan terakhir.
- **Anti timeout**: penilaian seed memuat chunk ASYNC (`loadArea` + `getChunkAtAsync`, satu slot per tick), bukan `getChunkAt` sinkron. Tiap load punya batas waktu 30 detik (`orTimeout`), kalau macet gagal rapi lalu dicoba ulang (box maks 3x, seed lanjut ke percobaan berikut). Konsep tidak berubah: box disiapkan saat `/create team`, `/team ready` hanya retry.
- Verifikasi: hanya cek keseimbangan kurung/kurawal. Belum dikompilasi dengan paper-api asli dan belum dites di server.

## Tahap 5.5 (2.0.9) - hadiah quest untuk raja + prefix tim
- **Hadiah quest (hanya RAJA yang menerima)**, dibagikan saat quest selesai (quest Raja tidak ada hadiah):
  - Besi: 16 golden carrot, 1 shield, 1 iron sword, 1 iron pickaxe. (Asumsi: "1 sword" = iron sword.)
  - Diamond: 12 golden apple, 4 ender pearl.
  - Mob: 1 diamond sword, 1 diamond chestplate. (Asumsi: chestplate = diamond.)
  - Enchant: 2 enchanted book, Protection III dan Sharpness III.
  - Notif hanya ke anggota tim itu: "Hadiah quest <quest> untuk Raja <nama>: <isi>". Info quest PRIVAT: tidak ada lagi broadcast "Tim X menyelesaikan quest Y (n/5)" ke semua orang; progres dan penyelesaian hanya ke anggota tim itu, ditambah pesan `[ADMIN]` ke admin online yang bukan anggota tim tersebut (termasuk "semua tim selesai").
  - Raja offline: hadiah ditunda (`Team.rewardPending`, tersimpan di `data.yml` `teams.<id>.rewardPending`) dan diberikan saat raja online (dicek tiap 2 detik di `kingUpkeep`). Inventory penuh -> sisa dijatuhkan di kaki raja. Nether star + Glowing raja tidak diubah.
- **Prefix tim** (`TeamPrefix.java`): `[NAMATIM] namapemain` (nama tim huruf besar, warna per tim dari palet berdasar id) di chat (`AsyncChatEvent` renderer) dan tab list (`playerListName`, disegarkan tiap 2 detik + saat join, jadi ikut berubah saat pindah tim/reset). Pemain tanpa tim tampil normal. Chat lokal 30 blok tidak berubah.
- Verifikasi: hanya cek keseimbangan kurung/kurawal. Belum dikompilasi dengan paper-api asli dan belum dites di server.

---
# ARSIP V1 (Civilization 1.0.x, hanya referensi)

- [x] **Tahap 1**: Inisialisasi Repo (`pom.xml`, `build.yml`, `progres.md`, `bug.md`), `plugin.yml`, `CivilizationPlugin.java`, `GameStateManager.java` (`data.yml`), dan `DebugLogger.java` (`debug.yml`).
  - Ringkasan: `GameStateManager` menyimpan phase, seed, spawn/batas 4 tim (hardcoded sesuai geometri spec), anggota tim, eliminated per UUID, waktu mulai. Save instan lewat `save()` + auto-save 60 detik (async-safe: snapshot di main thread). Load di `onEnable`, deteksi game aktif untuk auto-resume. `DebugLogger` menulis baris berstempel waktu ke `debug.yml` (format list YAML, thread-safe).
  - Catatan: pom.xml template diperbaiki (URL markdown dibersihkan, tag `<id>` di dependency dihapus).
- [x] **Tahap 2**: `TeamManager.java` (4 Tim, pembagian RANDOM penuh, toggle host main, anti friendly-fire).
  - REVISI: mode MANUAL dihapus; pembagian selalu acak otomatis. Tim WAJIB sama jumlah (2/2/1/1 dianggap tidak adil). Jumlah pemain tidak harus kelipatan 4 dan start tidak dibatalkan: perTim = max(1, n/4), kelebihan pemain dipilih acak jadi "benched" (tanpa tim -> SPECTATOR di Tahap 5, bisa dimasukkan admin lewat late-join). Contoh: 10 -> 2/2/2/2 + 2 benched; 6 -> 1/1/1/1 + 2 benched; 3 -> 1/1/1/0. Start ditolak hanya jika pemain eligible < 2.
  - Ringkasan: `TeamManager` (juga `Listener`). `eligiblePlayers(host)` = online dikurangi host bila HOST MAIN OFF; `validateStart(host)` -> null jika boleh start; `assignRandom` (shuffle pemain + urutan tim, jumlah per tim sama, return daftar benched); `assign`/`unassign` (late-join oleh admin), `toggleHostPlays`, `unassignedOnline(host)`. Semua perubahan langsung `state.save()` + log ke `debug.yml`.
  - Anti friendly-fire: melee, projectile (shooter), TNT (`getSource`), End Crystal (pemukul dicatat di PDC crystal), splash potion negatif, lingering cloud negatif. Self-damage sengaja tidak diblokir.
  - Catatan untuk Tahap 3-4: tim bisa kosong (misal 2-3 pemain) -> spawn/border tim kosong dilewati, dan deteksi pemenang hanya menghitung tim yang punya anggota.
  - Verifikasi: compile JDK 21 `-Xlint:all` lolos tanpa warning (memakai stub API Bukkit).
- [x] **Tahap 3**: `WorldAndBorderManager.java` (Generate `civil_world` + filter bioma layak, geometri 4 kotak border `100x100` jarak 50 blok dari `0,0`, anti-nyangkut clamp, dan border global `1000x1000`).
  - Ringkasan: `generate()` hapus world lama, coba seed acak (maks 15) sampai bioma 5 titik per kotak aktif bukan ocean/river dan `safeSpawn` tiap kotak ketemu, lalu simpan `state.seed`, buat `civil_world_nether`, pasang border global 1000. `loadWorlds()` untuk resume. `applyAllBoxes()`/`releaseAllBoxes()` pakai border per-pemain (visual), `onMove`, `onTeleport` (batalkan tujuan di luar kotak), dan `enforce()` tiap tick menjepit pemain ke kotak timnya selama FASE_0. Mode TES: hanya `testBoxes` kotak pertama yang dicek.
- [x] **Tahap 4**: `PhaseListener.java` (`FASE_0` max diamond + nether tutup, `FASE_1` PvP off + nether buka, `FASE_2` PvP on + hardcore 1x mati + eliminasi tim & deteksi pemenang).
  - Ringkasan: `PhaseListener.setPhase(Phase)` dipanggil Tahap 5: FASE_0 pasang border kotak + catat `startTime`, FASE_1 lepas border kotak. "Max diamond" = tidak ada Netherite karena Nether ditutup di FASE_0. Nether hanya terbuka di FASE_1 (cari Netherite), ditutup lagi di FASE_2 (pemain yang masih di Nether dipindah ke spawn tim). The End ditutup total di semua fase aktif (`PlayerPortalEvent` NETHER_PORTAL/END_PORTAL dibatalkan). PvP mati di FASE_0 dan FASE_1, aktif hanya di FASE_2 (melee, projectile, TNT, End Crystal lewat `TeamManager.resolveAttacker`). FASE_2: mati 1x -> `eliminated`, respawn di spawn tim lalu SPECTATOR (juga saat join ulang). Tim habis -> umumkan; mode normal sisa <=1 tim -> `FINISHED` + `winner`; mode TES hanya umumkan "TES: tim X tereliminasi". Respawn FASE_0/1 tanpa bed -> spawn tim.
- [x] **Tahap 5**: `CivilGuiManager.java` & `CivilCommand.java` (`/civil` Lobby GUI, Active Game Late-Join GUI, `/civil fase1`, `/civil fase2`, `/civil reset`).
  - REVISI: kelebihan pemain tidak lagi jadi benched/SPECTATOR; `validateStart` menolak start (dibatalkan) kalau pemain eligible > jumlah tim dan bukan kelipatannya. Ringkasan: `CivilGuiManager` (GUI + aksi game) dan `CivilCommand`. `/civil` membuka Lobby GUI (HOST MAIN, START, Panel TES) saat IDLE, Late-Join GUI saat game aktif (pilih pemain tanpa tim lalu klik tim), atau Panel TES saat mode TES. `/civil fase1` hanya dari FASE_0, `/civil fase2` hanya dari FASE_1, `/civil reset` melepas border, reset state, SPECTATOR -> SURVIVAL, hapus world. START: validasi, generate world, bagi tim acak, teleport ke spawn tim, `setPhase(FASE_0)`. Panel TES: pilih 2/3/4 kotak, START TES, FASE 1, FASE 2, RESET.
- [x] **Revisi 1.0.1 (4 tim only)**: tidak ada lagi 2/3 kotak. Tim SELALU 4. Start HANYA jika pemain eligible kelipatan 4 (4, 8, 12, ... 100 pun boleh, tanpa batas atas, tiap tim sama besar). Selain itu (1-3, 5, 10, dst) start dibatalkan: tidak ada benched, tidak ada SPECTATOR saat start. Panel TES tinggal 1 pemain + 4 kotak tetap (pilihan 2/3 kotak dihapus, `testBoxes` dihapus dari `data.yml`).
- [x] **Revisi 1.0.2 (spectator, lokasi terakhir, auto-hapus world)**:
  - Game AKTIF: pemain tanpa tim (login telat, atau host HOST MAIN OFF saat START) -> SPECTATOR di tengah world game. Game belum mulai (IDLE): tidak ada spectator. Admin tetap bisa masukkan pemain ke tim lewat Late-Join GUI (otomatis SURVIVAL + tp ke spawn tim).
  - Posisi terakhir di `civil_world`/`civil_world_nether` disimpan saat quit dan saat plugin disable (`data.yml: lastLoc`), lalu pemain di-tp balik saat login. Nether yang sedang ditutup -> spawn tim. Daftar spectator juga disimpan (`spectators`) supaya yang offline dipulihkan ke SURVIVAL saat login setelah game berakhir.
  - Game selesai (menang) -> hitung mundur 30 detik -> `cleanupGame()`: pemain ke world utama, world game dihapus, state reset. Restart/stop server TIDAK menghapus world. Kalau server restart saat phase FINISHED, world dihapus saat plugin enable.
  - Game tetap jalan walau semua pemain offline (tidak ada logika yang bergantung pada pemain online; state + world tetap).
- [x] **Tahap 6 (1.0.3)**: Audit Restart Safety, Portal Linking Nether, Edge-Case & Final Build Check.
  - Restart safety: world game dimuat ulang di `onEnable` (phase aktif), posisi terakhir + spectator tersimpan di `data.yml`, phase FINISHED saat boot -> world dihapus. Stop/restart tidak menghapus world.
  - Portal: handler portal HANYA untuk world game (portal lobby tidak diblok lagi). Nether FASE_1 diarahkan eksplisit `civil_world` <-> `civil_world_nether` (x8 / x/8). Border Nether = 1000/8.
  - Edge-case diperbaiki: PvP-off hanya di world game; bed lobby tidak dipakai respawn (respawn ke spawn tim kalau bed bukan di world game).
- [x] **Revisi 1.0.5 (panel bersama + world gen bagus)**:
  - Hanya 1 game. `/civil` saat game aktif (normal maupun TES) = Panel Game yang sama untuk SEMUA admin (permission `civilization.admin`), tidak terikat pembuat game: masukkan pemain ke tim (daftar = semua pemain online tanpa tim, termasuk admin spectator), FASE 1, FASE 2, RESET (klik 2x dalam 5 detik). Panel TES tinggal tombol START TES.
  - World gen: pencarian seed 1 percobaan per tick (tidak freeze/watchdog), maks 40 percobaan. Filter bioma allow-list (plains/forest/birch/dark forest/taiga/meadow/cherry grove, >= 85% sampel per kotak, tanpa laut/sungai/pantai). Filter terrain di sekitar spawn tiap kotak: selisih tinggi <= 16, tinggi <= 120, air <= 2 kolom, pohon >= 6 kolom dari 64 sampel. START divalidasi ulang setelah world siap (pemain bisa berubah).
- [x] **Revisi 1.0.6**: semua aksi admin (START/START TES, FASE 1, FASE 2, RESET, masukkan pemain ke tim) dicatat ke `debug.yml` dengan kategori `[ADMIN]` + nama pelaku (atau `console`), termasuk START yang ditolak.
- [x] **Revisi 1.0.7 (sistem 5 quest + raja)**: `QuestManager.java`, command `/quest` (GUI progress tim sendiri) dan `/raja <nama>`. 5 quest per tim: Raja, Besi (gabungan tim 64 iron ingot), Diamond (diamond pickaxe + sword), Mob (40 monster dibunuh tim), Enchant (enchant 1 item). Progress tersimpan di `data.yml` (`quests.*`). FASE 1 TERKUNCI (command & tombol panel) sampai ke-4 tim selesai 5/5; tidak ada tombol force; mode TES melewati gerbang.
  - Raja: vote `/raja <nama>` hanya untuk anggota tim sendiri, tidak boleh diri sendiri (tab-complete juga hanya anggota tim). Semua anggota tim harus online; jika ada yang offline vote dibatalkan + info "<nama> sedang offline, vote raja dibatalkan." Suara diganti boleh sampai semua memilih. Seri -> vote ulang. Raja yang sudah terpilih tidak berubah walau admin menambah pemain. Tim 1 orang -> raja otomatis; tim 2 orang (tidak mungkin vote) -> raja acak.
  - Privasi: vote dan detail quest hanya terlihat tim sendiri; tim lain hanya melihat broadcast "Team X menyelesaikan quest Y (n/5)".
- [x] **Revisi 1.0.8 (hadiah raja)**: raja yang terpilih dapat 1 nether star (sekali, `kingRewarded` tersimpan; tunggu sampai raja online; inventory penuh -> dijatuhkan) dan efek Glowing permanen (tanpa partikel/ikon). Glowing dicek tiap 2 detik di SEMUA fase aktif + langsung 2 tick setelah respawn, jadi tidak hilang saat mati di FASE 0/1 atau minum susu. Raja tereliminasi di FASE 2 -> glow dilepas. Saat game berakhir glow dilepas dari semua raja (yang offline dibersihkan saat login lewat `glowing` di `data.yml`). Nether star TIDAK diberikan ulang saat raja mati.
- [x] **Tahap 7 (1.0.9)**: nama team, `/team`, chat lokal 20 blok, world TerraformGenerator.
  - `/team` (semua anggota): daftar anggota Online/Offline + tanda Raja. `/team <nama>` hanya raja, hanya 1x (nama 1-16 karakter: huruf, angka, spasi, `_`, `-`). Nama tersimpan di `data.yml` (`teams.TEAM_x.customName`), dipakai di semua pesan (eliminasi, menang, quest, GUI) lewat `GameStateManager.teamName(t)`, dan di-reset saat game reset.
  - Chat lokal (`LocalChat.java`): selama game aktif, pesan dari pemain di world game hanya diterima pemain di world yang sama dalam radius 20 blok.
  - World overworld game digenerate dengan plugin TerraformGenerator (`WorldCreator#generator("TerraformGenerator")`, juga saat resume); Nether tetap vanilla. `plugin.yml` memakai `depend: [TerraformGenerator]`, jadi jar TerraformGenerator wajib ada di folder plugins.
- [x] **Revisi 1.0.10 (border 1500 + chest loot)**:
  - Filter bioma dihapus (TerraformGenerator mengembalikan `river` yang sama untuk semua seed sebelum chunk digenerate); seleksi world hanya `terrainOk` + `spawnsOk`.
  - Border overworld 1500 dan Nether 1500 (tidak lagi /8). Portal Nether skala 1:1 (koordinat sama persis dengan overworld), jadi tidak ada penjepitan.
  - `LootChests.java`: 30 chest random di overworld, dibuat bertahap (1 titik per 10 tick, setelah world siap) supaya generate chunk TerraformGenerator tidak membekukan server (tidak dibuat ulang saat resume). Jarak >= 100 dari semua kotak tim dan >= 50 antar chest. Isi 1-3 item, tiap item stack 1-2 (dibatasi max stack item): iron, gold, golden carrot, wind charge, diamond, ender pearl, golden apple (bobot besar ke kecil), diamond sword dan 4 diamond armor (chance kecil).
- [x] **Revisi 1.0.11 (world random)**: semua filter world (bioma, air, tinggi, pohon) dihapus; world dibuat random, hanya cek titik spawn aman tiap kotak (`spawnsOk`). TerraformGenerator jadi `softdepend`: dipakai kalau jarnya ada, kalau jar dihapus world otomatis vanilla tanpa perlu build ulang.
- [x] **Revisi 1.0.12**: advancement tidak diumumkan ke chat selama game aktif, dicatat di `debug.yml` kategori `[ADV]` (resep tidak dicatat). Chest loot: 100 chest, jarak antar chest 30 blok. Titik spawn tidak boleh di atas log/daun (spawn di tanah di bawah pohon).
- [x] **Revisi 1.0.11 (admin eliminasi pemain)**: panel game punya tombol PEMAIN (slot 13) yang membuka daftar per tim (nama tetap tampil walau offline; urutan: offline hidup, online hidup, tereliminasi; maks 10 per tim ditampilkan). Klik 2x dalam 5 detik pada pemain hidup untuk eliminasi manual (hanya FASE 2). Eliminasi memakai `PhaseListener#eliminate` sehingga tim otomatis tereliminasi dan pemenang ditentukan seperti biasa; pemain online dijadikan spectator.
- [x] **Revisi 1.0.14 (rescue pemain)**: hanya di FASE 0, tiap 1 detik, pemain yang punya tim, masih hidup, bukan spectator, dan tidak berada di `civil_world` otomatis dipindah ke spawn aman timnya di kotak (`WorldAndBorderManager#rescue`, log `[WORLD] Rescue` hanya sekali per episode, dengan keterangan GAGAL kalau teleport ditolak; dicoba lagi tiap detik tanpa spam pesan). Pemain di luar kotak saat FASE 0 tetap ditangani `enforce`.
- [ ] **Tahap 8+**: belum ada.

## MODE TES (tambahan permintaan, berlaku lintas tahap)
- Tujuan: `/civil tes` membuka panel tes. 1 pemain bisa simulasi sendirian; pilih jumlah kotak 2 / 3 / 4; alur fase sama seperti normal (`/civil fase1`, `/civil fase2`, `/civil reset`, plus tombol GUI) tapi hanya untuk tes.
- [x] Tahap 2 (sudah): `state.testMode` + `state.testBoxes` (2-4, tersimpan di `data.yml`), `TeamManager.setTestMode/setTestBoxes`, `validateStart` mode TES cukup 1 pemain, `assignRandom` mode TES memakai TEAM_1..N dan host selalu masuk TEAM_1 (HOST MAIN diabaikan), kotak lain kosong.
- [x] Tahap 3: generate world/border hanya untuk tim yang punya kotak aktif (`testBoxes`); kotak kosong tetap boleh dibuat tapi tanpa pemain.
- [x] Tahap 4: mode TES tidak auto-`FINISHED` (cukup umumkan "TES: tim X tereliminasi"); mode normal tetap menghitung hanya tim yang punya anggota.
- [x] Tahap 5: command `/civil tes` + panel tes (pilih 2/3/4 kotak, tombol Start TES, lanjut fase 1/2, reset).
