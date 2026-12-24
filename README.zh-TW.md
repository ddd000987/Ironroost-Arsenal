# 鐵巢-軍備（Ironroost-Arsenal）1.1.0

[English](README.md) | 繁體中文

> **Ironroost-Arsenal 是兩個插件合併而成：[SunlitTurrets](https://github.com/SunlitTown/SunlitTurrets) 和 MathiasMC 的
> [BattleDrones](https://github.com/MathiasMC/BattleDrones)**（經由它的
> [Paper 26.4 移植版](https://github.com/SunlitTown/BattleDrones-Paper26.4)）。
>
> 和原版的差異：
> - 兩個插件合成一個：砲塔和無人機共用同一套彈藥、同一套目標規則和同一套選單。
> - 只有一個指令 `/arsenal`（簡寫 `/ars`），權限都以 `ironroost.arsenal.` 開頭。
> - 不會把任何使用統計送出去，也沒有更新檢查（BattleDrones 原本兩者都有）。
> - 無人機改用 Vault 的錢或物品付費，不再用 BattleDrones 自己的 coins。
> - 不匯入 SunlitTurrets 或 BattleDrones 的資料，伺服器從頭開始。
> - 和 BattleDrones 一樣採用 GPL-3.0 授權，詳見 [NOTICE](NOTICE)。
>
> **槍械（1.1.0）是從 DeeCaaD 和 CJCrafter 的 [WeaponMechanics](https://github.com/WeaponMechanics/WeaponMechanics)
> 合併而來**（4.3.1 版，MIT 授權，詳見 [NOTICE](NOTICE)）。和 WeaponMechanics 的差異：
> - 是 Ironroost-Arsenal 的一部分，不是獨立插件：槍械和砲塔、無人機共用彈藥清單、保護插件掛鉤、商店、金錢設定和語言檔，指令是
>   `/ars gun`，權限以 `ironroost.arsenal.gun.` 開頭。
> - 為 Paper 26.4 重寫，不用伺服器內部程式（NMS）、Kotlin 或封包；超過約 1.8 倍的放大只有在你裝了 PacketEvents 時才會用它。
> - 有自己的設定檔（`guns/*.yml`，一把武器一個檔案）；WeaponMechanics 的設定檔不能直接拿來用。
> - 內建十四種武器，附原創模型和 Ironroost-Arsenal 的資源包，由玩家自己安裝。
> - 後座力只會讓視角往上跳，開槍後不會自己降回來。
> - 沒有帶過來的：圖案擴散、用經驗當彈藥、WeaponMechanics 自己的指令、資料庫、統計、API 和事件（Ironroost-Arsenal 有自己的
>   四個槍械事件），以及 WorldGuard 自訂旗標。

給 Paper 26.4 伺服器用的砲塔與無人機插件。玩家放下砲塔方塊，砲塔會自動攻擊射程內的目標。
右鍵砲塔打開選單，可以設定要打玩家、怪物、動物還是其他生物，優先打誰，開關維和模式，
管理信任名單、放彈藥、升級和修理。無人機會飛在主人身邊，用同一套彈藥和目標規則打附近的目標。1.1.0 起，玩家還可以拿槍、
手榴彈和急救針，一樣用同一套彈藥和保護規則。

**目前狀態：1.1.0，新增槍械。** 1.0.0 的功能都還在，自動測試有 1,796 項。目前只有一部分在真的伺服器上試過，
槍械還沒有（見[已知限制](#已知限制)），請先在測試伺服器試過再放上正式伺服器。

![Paper 26.4 測試伺服器上的 /ars status 畫面](docs/images/status.png)

*Paper 26.4 測試伺服器上的 `/ars status`（0.7.0 版）：儲存方式、資料庫、單位數量和找到的選配插件。*

這份說明是寫給伺服器主看的，不需要會寫程式。

---

## 目錄

1. [有哪些功能](#有哪些功能)
2. [安裝](#安裝)
3. [需要哪些插件](#需要哪些插件)
4. [設定檔在哪裡、怎麼改](#設定檔在哪裡怎麼改)
5. [config.yml 每個區塊在做什麼](#configyml-每個區塊在做什麼)
6. [選單和商店](#選單和商店)
7. [無人機](#無人機)
8. [槍械](#槍械)
9. [資料儲存與多台伺服器](#資料儲存與多台伺服器)
10. [指令](#指令)
11. [權限](#權限)
12. [語言](#語言)
13. [維和模式怎麼用](#維和模式怎麼用)
14. [用錢升級和修理](#用錢升級和修理)
15. [怎麼自訂砲塔種類](#怎麼自訂砲塔種類)
16. [Placeholder（PlaceholderAPI）](#placeholderplaceholderapi)
17. [給插件開發者](#給插件開發者)
18. [從 SunlitTurrets 或 BattleDrones 換過來](#從-sunlitturrets-或-battledrones-換過來)
19. [已知限制](#已知限制)

---

## 有哪些功能

- **六種無人機**（`drones/*.yml`）：機槍、雷射、治療、迫擊砲、追蹤飛彈、護盾。無人機跟著
  主人，預設對付射程內的怪物；可以停在原地、用無人機遙控器手動瞄準，或叫它追著目標打。見[無人機](#無人機)。
- **十四種手持武器**（`guns/*.yml`，1.1.0 新增）：突擊步槍、手槍、左輪、衝鋒槍、霰彈槍、精確射手步槍、狙擊槍、機槍、
  火箭筒、三種手榴彈、空襲標記和急救針。有射擊模式、後座力、瞄準鏡、換彈、打頭打腳、雙持手槍、槍械商店和附原創
  模型的資源包。見[槍械](#槍械)。
- **九種內建武器**（`weapons/*.yml`）。武器決定怎麼開火：傷害、射速、命中率、吃什麼彈藥、特效。砲塔和無人機種類
  指定用哪一種武器，武器的任何數值都能在種類檔裡另外改。
- **五種內建砲塔**（每種一個 `turrets/*.yml` 檔案，數值都能改，每種都有 3 級）。
  裝了材質包時約兩格高，會把方塊整個包住，上面那格要空著才能放：
  - **速射砲塔**（`rapid.yml`，方塊：雕紋凝灰岩磚）：兩根砲管輪流發射輕型砲彈，命中時小範圍爆炸。裝了材質包會看到開火的
    那根砲管往後縮。
  - **機槍砲塔**（`machine_gun.yml`，方塊：浮雕深板岩）：用機槍無人機的武器，對單一目標高速射擊。裝了材質包會看到六根
    槍管邊打邊轉。
  - **攻城砲塔**（`siege.yml`，方塊：浮雕磨製黑石）：射出拋物線砲彈，落地炸一整片，越外圈傷害越少。
    預設**不破壞方塊**。
  - **緩速砲塔**（`slowness.yml`，方塊：浮冰）：打中給緩速效果，會先打還沒被緩速的目標。
  - **治療砲塔**（`healing.yml`，方塊：海燈籠）：幫主人、信任名單、同城鎮的人和寵物補血。預設不用彈藥。
  - **自訂範本**（`example-custom.yml`，預設關閉）：全中文註解的範本，照著改就能做新砲塔。
- **單一商店**（`/ars shop`）：槍械、砲塔、無人機、彈藥分成四個分頁。見[選單和商店](#選單和商店)。
- **選單**：右鍵砲塔打開。可以開關砲塔、選攻擊對象（玩家／怪物／動物／其他）、
  優先攻擊（最近、最遠、血最少、血最多）、維和模式、信任名單、彈藥、升級、修理、拆除。按彈藥按鈕看砲塔的彈藥。
- **彈倉**（砲塔和無人機）：用數字和進度條顯示有多少彈藥。拿著彈藥點進度條（右鍵放一個）、拖過去，或在自己的物品欄 shift 點彈藥，
  數字就會增加。上限是 `turrets/`、`drones/` 檔案裡每一級的 `max-ammo`。放進去的彈藥不能再拿出來（`ammo.take-out`）。
- **維和模式**：只打先動手的玩家和拿著危險物品的玩家，怪物照打。見下面[維和模式怎麼用](#維和模式怎麼用)。
- **信任名單**：名單上的人和他們的寵物永遠不會被打。
- **彈藥**：七種共用彈藥（`ammo.yml`）涵蓋槍械、砲塔和無人機，一個物品就是一發，另有無限彈藥盒可放進彈倉或帶在身上，以及讓槍械直接換彈的彈藥袋和彈藥箱。
  沒子彈就停火。只有真的射出去的才扣（打偏也算）。拆掉砲塔會退回放進去的彈藥，砲塔一開始附的彈藥不退。
- **升級**：付物品、錢或兩者都要，砲塔就升一級（射程、傷害、血量、彈藥容量等變強）。
- **砲塔血量**：砲塔會被玩家、箭、爆炸打壞（槍的子彈、近戰武器和爆炸也會，算在開槍的人身上），一段時間沒被打會慢慢回血。
- **修理**（預設關閉）：花錢把受傷的砲塔補回血量。
- **爆擊、護甲、命中效果、擊殺掉落、傷害飄字、轉頭動畫、頭頂資訊**：每一項都能開關、調整。
- **伺服器規則**：Towny 城鎮保護、世界黑白名單、每人數量上限（可依權限分級）、砲塔間距、
  砲塔周圍保護（別人不能在旁邊放方塊、挖地）、主人離線停火、禁止 PvP 的地方不打玩家
  （世界設定、Towny 城鎮、WorldGuard 區域、Lands、GriefPrevention 領地）。
- **保護插件都是選配**：一個都沒裝也能用。WorldGuard、Towny、Lands、GriefPrevention 有裝會自動接上，
  開火前就先照它們的規則判斷，不會把子彈浪費在會被擋下的射擊上。無人機和槍的傷害仍然以擁有者或開槍者的名義
  走伺服器正常的傷害事件，其他保護插件也能取消；被取消的攻擊不會有任何附帶效果（緩速、擊退、指令、傷害飄字都不會發生）。
  砲塔的傷害不帶玩家（擁有者離線時砲塔照樣運作），所以砲塔只看 Ironroost-Arsenal 自己的判斷。
- **語言檔**：選單、訊息、頭頂資訊、飄字、物品名字等所有文字都在語言檔裡，可以自己改。
  全伺服器用同一種語言，在 `config.yml` 選（內建英文和繁體中文）。想讓每位玩家看自己的語言，
  請搭配 Triton 這類翻譯插件。見[語言](#語言)。

---

## 安裝

1. 確認伺服器是 **Paper 26.4**，Java 是 **25** 版。
2. 把 `Ironroost-Arsenal-1.1.0.jar` 放進伺服器的 `plugins/` 資料夾。
3. （要用錢升級或修理的話）也裝好 Vault 和經濟插件，見下一節。
4. 重開伺服器。第一次開服會自動產生 `plugins/Ironroost-Arsenal/` 資料夾和所有設定檔。
5. 給自己一座砲塔試試看：`/ars give 你的名字 turret rapid`，放下去，右鍵打開選單。試槍的話：
   `/ars give 你的名字 gun rifle` 和 `/ars give 你的名字 ammo rifle-round 60`。
6. （選用）把 `Ironroost-Arsenal-pack-1.1.0.zip` 給玩家，就能看到槍的模型、聽到槍聲。見[資源包](#資源包槍的模型和音效)。

開服時如果設定檔有寫錯的地方，後台會列出來，插件會用預設值繼續跑，不會整個壞掉。

---

## 需要哪些插件

| 插件 | 一定要裝嗎 | 用途 |
| --- | --- | --- |
| Paper 26.4 | 一定要 | 伺服器本身 |
| Vault | 不用 | 要「用錢升級」或「用錢修理」才需要 |
| 支援 Vault 的經濟插件 | 不用 | 和 Vault 一起裝，才有錢可以扣 |
| Towny | 不用 | 有裝會自動接上：限制砲塔放哪裡、不打同城鎮／同國家／盟友 |
| WorldGuard | 不用 | 有裝會自動接上：禁止 PvP 的區域裡砲塔不打玩家，也可以列出某類目標不打的區域 |
| Lands | 不用 | 有裝會自動接上：照主人在領地裡的角色權限（能不能打玩家、打動物），同領地、同國家的人不打 |
| GriefPrevention | 不用 | 有裝會自動接上：設成禁止 PvP 的領地不打玩家，主人沒有容器權限的領地裡不打動物 |
| Triton（或其他翻譯插件） | 不用 | 想讓每位玩家看自己的語言才需要 |
| PacketEvents | 不用 | 只有想讓瞄準鏡放大超過約 1.8 倍、又不讓玩家變慢時才需要 |
| HuskSync（或其他背包同步插件） | 不用 | 讓槍和子彈數跟著背包在伺服器之間同步 |

不要在裝了 Ironroost-Arsenal 1.1.0 的伺服器上同時裝 WeaponMechanics：兩邊的槍會搶同樣的按鍵。

什麼都不裝也能正常使用。沒裝 Vault 或經濟插件時，要付錢的地方會在選單上顯示「無法使用」，
不會出錯，也不會讓人免費升級。

---

## 設定檔在哪裡、怎麼改

都在 `plugins/Ironroost-Arsenal/` 底下：

| 檔案 | 放什麼 |
| --- | --- |
| `config.yml` | 全部共用的設定（下一節逐段說明） |
| `menus.yml` | 選單版面：每個按鈕放哪一格、用什麼物品當圖示、要不要隱藏 |
| `lang/zh_tw.yml`、`lang/en_us.yml` | 遊戲裡看到的所有文字，一個檔案一種語言。伺服器用 `config.yml` 選的那一種，見[語言](#語言) |
| `ammo.yml` | 彈藥種類：用哪種物品、一個物品算幾發、是不是只認 `/ars turret giveammo` 給的特製物品 |
| `weapons/*.yml` | 一個檔案一種武器：開火方式、傷害、射擊間隔、命中率、彈藥、特效 |
| `drones/*.yml` | 一個檔案一種無人機：外觀、飛行、用哪種武器、永遠不打哪些生物、血量、磨損、被摧毀後怎麼處理、每級數值 |
| `guns/*.yml` | 一個檔案一種手持武器：物品、射擊模式、擴散、後座力、彈匣和換彈、瞄準鏡、傷害、爆炸、音效、商店價格。見[槍械](#槍械) |
| `resourcepack/` | Ironroost-Arsenal 產生的資源包，每種風格一個（`Ironroost-Arsenal-pack-<風格>.zip`）、放你自己檔案的 `overrides/`，以及放自訂風格的 `styles/` |
| `turrets/*.yml` | 一個檔案一種砲塔：方塊、名字、用哪種武器、每級數值、升級價錢；武器的任何數值都能在這裡另外改 |
| `data/ironroost.db` | 已經放下的砲塔和其他資料（SQLite，見[資料儲存與多台伺服器](#資料儲存與多台伺服器)）。**不要手動改** |

改完任何一個檔案，在遊戲裡打 `/ars reload` 就會生效，不用重開伺服器。已經放下的砲塔會照新設定跑。

重新載入是「全部換或全部不換」。所有檔案會先讀完、檢查完；只要有一個不能用（格式錯、找不到武器、
兩種砲塔用同一個 id……），就什麼都不改，砲塔照原本的設定繼續運作，並列出哪個檔案、哪個設定、
錯的值和怎麼改。改好再重新載入一次。只是超出範圍的數值（例如射程寫 500）會改成安全的值、
列出提醒，重新載入照常完成。

**數值怎麼決定**：每個數字（range、damage、cooldown-ticks、max-targets、accuracy、max-ammo、
health……）照這個順序找，後面的蓋過前面的：內建預設 → `config.yml` 的 `unit-defaults` → 武器 →
砲塔種類 → 那一級（每一級從上一級開始算）。清單（例如武器吃哪些彈藥）是整個換掉，不會合併。
任何檔案都不能把射程設超過 64 格。

`config.yml` 最上面的 `config-version` 是這個資料夾的格式版本，不要改。之後更新若改了格式，
插件會自己把東西搬過去，你設定的值都會留著。

文字用 MiniMessage 格式寫顏色，例如 `<gold>金色字`、`<gray>灰色字`。

設定檔裡的註解是英文（語言檔 `lang/zh_tw.yml` 的註解是中文）。這份說明講每個區塊是做什麼的，細項看檔案裡的註解。

---

## config.yml 每個區塊在做什麼

很多區塊可以在 `turrets/*.yml` 用同樣的名字另外寫，只改那一種砲塔（下面標「每種可另設」的）。

### 基本

| 設定 | 用途 |
| --- | --- |
| `language` | 全伺服器用哪種語言（`en_us` 或 `zh_tw`，預設 `en_us`）。見[語言](#語言) |
| `scan-interval-ticks` | 砲塔多久找一次目標（20 tick = 1 秒）。越小反應越快，越吃效能。砲塔會一直瞄著找到的目標、每次開火前再檢查一次，所以射速比這個快的武器也能準時開火 |
| `idle-scan-interval-ticks` | 連續好幾次都沒找到目標的砲塔，改成多久找一次（預設 10）。閒置砲塔很多的伺服器可以省效能 |
| `max-sight-checks-per-scan` | 每次找目標最多檢查幾隻生物「中間有沒有牆」（和保護插件）（預設 24）。旁邊有刷怪塔時防止卡頓；沒檢查完的下一次接著查 |
| `autosave-seconds` | 砲塔資料最晚多久存一次檔 |
| `debug` | 在後台印更多訊息，找問題用 |

### `protection`：砲塔方塊本身的保護
誰能直接敲掉砲塔（只能用選單拆／主人可以敲／誰都可以）、敲掉會不會掉砲塔物品、
防不防爆炸、防不防火、防不防終界使者等生物。開了砲塔血量時，爆炸改成扣血。`remove-when-block-missing`（預設開）
會移除方塊被其他方式弄不見的砲塔（例如 WorldEdit）。關掉時，這種砲塔會留著，但不會再開火（就算方塊放回去也一樣），
拆掉時也不會退回任何東西（它的物品和彈藥可能已經退過了）；`/ars turret info` 會註明，管理員用 `/ars turret remove <id>` 移除。
停用中的砲塔要到拆掉時才檢查；那時方塊已經不見的話，一樣不退回任何東西。

### `interaction`：右鍵砲塔
右鍵要不要開選單、蹲下拿方塊右鍵時照常放方塊、管理員能不能開別人的砲塔選單。

### `removal`：用選單拆除
拆除時要不要還砲塔物品、背包滿了要不要掉在地上、拆除前要不要再確認一次、
信任名單上能開選單的人能不能用選單把砲塔拆走（`trusted-can-remove`，預設不行，只有主人和管理員能拆）。

### `commands`：指令
`/ars turret list` 每頁幾筆、`/ars turret give` 一次最多給幾個。

### `targeting`：怎麼選目標（每種可另設）
中間有牆要不要打、打不打隱形或隱身的人、創造或旁觀模式、主人和主人的寵物、
有取名字的生物、永遠不打的生物種類（預設盔甲座），以及把某種生物改算成別的類別。
`keep-target` 打開後，只要目標還能打、還看得到，就一直打同一個（預設關閉：每發都重新挑最好的目標）。
`excluded-regions` 列出 WorldGuard 區域 ID，某一類目標（玩家、怪物、動物、其他）在這些區域裡不打；`__global__` 表示到處都不打。

每次開火前都會再檢查一次目標（還活著、同一個世界、在射程內、看得到、仍然可以打）；
目標剛躲到牆後，砲塔會等一下，絕不穿牆打。攻城砲彈落地時會再照規則檢查一次（瞄準的那個目標也一樣），
砲彈還在飛時砲塔被拆掉的話，落地不會有任何效果。

### `peacekeeping`：維和模式（每種可另設）
見下面[維和模式怎麼用](#維和模式怎麼用)。

### `trusted`：信任名單
名單最多幾人、名單上的人能不能開選單、能不能改名單、要不要也不打他們的寵物。

### `owner-offline`：主人離線（每種可另設）
主人下線時砲塔要不要停火（預設不停），可以設下線後等幾秒才停。

### `towny`：Towny 城鎮（有裝 Towny 才有作用）
砲塔可以放在哪裡：只能自己的城鎮（預設）／自己城鎮或野外／任何城鎮／哪裡都行；
是不是只能放在自己的地塊；同城鎮、同國家、盟友要不要不打。
如果 Towny 出錯沒回應，城鎮規則管得到的地方暫時不能放砲塔，砲塔也先不打玩家，
插件每分鐘再問一次 Towny，恢復後就照常。

### `no-pvp-areas`：禁止 PvP 的地方
玩家之間不能互打的地方，砲塔只打怪物，不打玩家（範圍傷害也不會打到）。砲塔所在位置、砲彈落地的位置和玩家站的位置都會檢查。
預設開啟，每種來源可以各自關掉：世界本身的 PvP 設定、Towny 關掉 PvP 的城鎮、WorldGuard 把 `pvp` 設成 deny 的區域、
Lands 裡主人角色不能打玩家的領地、GriefPrevention 設成禁止 PvP 的領地。

`required-plugins` 列出一定要裝好、能正常運作，設備和槍才可以攻擊玩家的保護插件（例如 `[WorldGuard]`）。
只要其中一個沒裝，或任何保護插件呼叫失敗，設備和槍就先不打玩家、照樣打怪物，槍的爆炸也不破壞方塊，並不時在主控台警告；
`/ars status` 會顯示缺哪一個。

### `lands`：Lands 領地（有裝 Lands 才有作用）
主人有信任的領地裡被信任的玩家、同國家的玩家要不要不打；主人角色不能打動物的領地裡，動物要不要不打。

### `griefprevention`：GriefPrevention 領地（有裝 GriefPrevention 才有作用）
主人沒有容器權限的領地裡，動物要不要不打（和 GriefPrevention 自己保護動物的方式一樣）。

### `worlds`：世界
黑名單（列出的世界不能放）或白名單（只有列出的世界能放），以及不允許的世界裡已經放的砲塔要不要停火。

### `limits`：數量上限
每人預設最多 10 座。可以用權限分級提高（內建 VIP 20 座、MVP 40 座、不限），
名稱和數字可以自己加。也可以限制每個區塊最多幾座。每種砲塔每人幾座寫在 `turrets/*.yml` 的 `placement.max-per-player`。

### `spacing`：砲塔間距
兩座砲塔之間至少要隔幾格（預設 3），可以設定只限同一個人的砲塔。

### `near-turret`：砲塔周圍保護
砲塔旁邊幾格內別人不能放方塊、不能挖地，爆炸、活塞、火、水和岩漿、終界使者也動不了。
主人和信任名單上的人可以不受限。

### `ammo`：彈藥
整個彈藥功能的開關、預設容量、打光時通知主人、拆除或被炸時彈藥怎麼處理、
放進去的彈藥能不能再拿出來變成物品（`take-out`，預設不行：只有無限彈藥盒拿得出來；拆掉砲塔還是會退回彈藥）、
信任名單的人能不能放彈藥或拿東西出來、
初始彈藥是不是只給全新的砲塔物品（`starting-ammo-only-new-items`，預設是，拆下來再放不會再送）。

**彈藥種類**在 `ammo.yml`：共有七種共用特製彈藥，每個物品各值 1 發（箭和 TNT 不再是內建彈藥）。特製物品是看物品裡的隱藏標記和物品本身來認，不看名字；
普通彈藥和升級材料只收普通物品：改過名字、有說明文字、有自訂模型或附魔的物品，以及別的插件做的物品都不會被收走。可以自己加新的彈藥種類。

| 彈藥（`ammo.yml`） | 物品 | 商店 | 誰使用（每發消耗） |
| --- | --- | --- | --- |
| `pistol-round` | 鐵粒 | 30 發 9 元 | 手槍、左輪、衝鋒槍（1） |
| `rifle-round` | 金粒 | 30 發 15 元 | 突擊步槍、精確射手步槍、輕機槍、機槍砲塔／無人機（1）；狙擊槍（4，透過 `reload.ammo-per-shot`） |
| `shotgun-shell` | 紅色染料 | 10 發 13 元 | 泵動霰彈槍（1） |
| `light-shell` | 橘色染料 | 10 發 12 元 | 速射砲塔（1） |
| `heavy-shell` | 灰色染料 | 4 發 12 元 | 攻城砲塔、迫擊砲無人機（1） |
| `rocket` | 煙火火箭 | 1 發 10 元 | 火箭筒、追蹤飛彈無人機（1） |
| `energy-cell` | 海磷晶體 | 10 發 13 元 | 緩速砲塔、雷射／治療無人機（1）；護盾無人機（2） |

**無限彈藥盒**（`ammo.yml` 的 `infinite-box`，發光的終界箱，不能放置、使用或拿來合成）：
用 `/ars give <玩家> ammo infinite-box`（或 `/ars turret giveammo <玩家> infinite-box`）發給玩家。放進砲塔或無人機的彈倉
（每台一個）就不會耗盡彈藥；帶在玩家的主物品欄或副手時，槍械換彈不消耗彈藥物品（「全部放入」按鈕會把盒子留在身上）。
預設不在商店販售——在 `ammo.yml` 的 `infinite-box:` 底下加上 `shop:` 區塊就會出現在彈藥分頁。退回與掉落照一般彈藥規則
（`return-on-pick-up`、`return-on-break`、`drop-on-destroy`），但無人機被摧毀時永遠會保留它。

**彈藥袋和彈藥箱**（`ammo.yml` 的 `ammo-bags`）：幫槍械帶彈藥的束口袋。放在主物品欄或副手時，槍械會先用身上散裝的彈藥換彈，
用完再用袋子裡的；砲塔和無人機不會用袋子裡的彈藥。拿彈藥點袋子（或拿袋子點彈藥）就能放入，右鍵拿出一疊。
袋子下方的橫條和名稱會顯示裝了多滿，介紹會列出裡面的彈藥。

| 物品 | 商店價格 | 容量 | 手槍彈 | 步槍彈 | 霰彈 | 能量電池 | 輕型砲彈 | 火箭彈 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `ammo-bag` | 500 | 640 | 640 | 320 | 160 | 160 | 64 | 16 |
| `ammo-crate` | 1500 | 1920 | 1920 | 960 | 480 | 480 | 192 | 48 |

表中是只裝一種時的數量，也可以混著裝。重型砲彈不能裝。`ammo-bags.space` 設定每種彈藥佔多少容量（0 = 不能裝），
`ammo-bags.types` 設定有哪些袋子和它們的容量，也可以在那裡新增。用 `/ars give <玩家> ammo ammo-bag` 發給玩家。
彈藥記在物品上，所以丟掉、交易或放進箱子時都會跟著袋子走。

武器吃哪些彈藥、用掉的順序，寫在 `weapons/*.yml` 的 `ammo.items`（砲塔種類可以另外改）；
寫 `accept-all: true` 而不寫清單就是全部都吃。彈藥代號打錯、需要彈藥卻是空清單、清單和 `accept-all` 同時寫，
都算錯誤，重新載入會被拒絕，所以寫錯不會讓砲塔多吃你沒打算給它的彈藥。
已經存在的彈藥種類，重新載入時也不能改它用的物品或一個物品算幾發（砲塔裡已有的彈藥拿出來會變成別的東西）；請改加一個新代號的種類。
真的要改舊種類，請在關服、而且沒有砲塔裝著那種彈藥時再改。

彈藥怎麼用掉、怎麼還：

- 不是玩家放進去的彈藥（初始彈藥、用 `/ars turret setammo` 設的）最先用掉，而且永遠不能拿出來變成物品。
- 接著照武器清單的順序用。砲塔不吃的種類（或從 `ammo.yml` 刪掉的種類）會保留，但不會射出去，也不能換成別的種類。
- 退回的（或 `take-out` 打開時拿出來的）只會是當初放進去的那種、完整的物品，而且不會超過背包放得下的量（放不下的留在砲塔裡）。
- 每一輪射擊會先把需要的彈藥預留起來，最後只扣真的射出去的：打偏也算，砲彈在發射時扣一次、不管炸到幾個，治療光束要真的補到血才扣。

### `upgrade`：升級
整個升級功能的開關、誰能升級（只有主人／能開選單的人）、升級前要不要再確認、
升級音效、別人幫你升級時要不要通知你、拆掉再放回去要不要保留等級。
每一級的數值和價錢寫在 `turrets/*.yml` 的 `levels`。

### `money`：用錢
要不要允許用錢付費、金額有小數時要不要無條件進位成整數（經濟插件只用整數時請保持 `true`）。
見[用錢升級和修理](#用錢升級和修理)。

### `repair`：修理（預設關閉，每種可另設）
花錢把受傷的砲塔補回血量。可以設定誰能修、每補 1 點血多少錢（0 = 免費）、最低收費、
錢不夠時要不要修多少算多少、被打之後要等幾秒才能修（避免打架打到一半一直修）、音效、通知主人。

### `display`：頭頂資訊
砲塔上方用文字顯示主人、種類、等級、彈藥、血量。可以設定什麼時候看得到（一直／靠近時／看著時）、
誰看得到、高度、大小、背景、陰影、穿牆、停火時要不要藏起來。顯示哪幾行寫在語言檔的 `display.lines`。

### `health`：砲塔血量（每種可另設）
砲塔能不能被打壞、預設血量。玩家敲、投射物、爆炸三種各自有開關和倍率；誰的攻擊算數
（主人、信任的人、同城鎮的人、創造模式）；多久沒被打開始回血；被打壞時掉不掉物品、保不保留等級；
被打時通知主人。每級的血量上限寫在 `turrets/*.yml` 的 `health`。

### `critical`：爆擊（每種可另設）
爆擊的開關、預設機率和倍率、治療砲塔要不要也會爆擊、爆擊的音效和粒子。
每級的機率和倍率寫在 `turrets/*.yml` 的 `crit-chance`、`crit-multiplier`。

### `armor`：護甲和盾牌（每種可另設）
交給遊戲本身算（預設）、插件自己算（可以調整護甲效果多強、要不要扣護甲和盾牌耐久），或完全無視護甲。

### `on-hit-effects`：命中效果
打中時要不要套用砲塔種類設定的效果（藥水、著火、凍傷、擊退、拉過來），盾牌擋下時算不算。
也可以用後台身分執行指令，但**預設關閉**，因為指令有完整的後台權限，開之前請想清楚（有每秒次數上限）。

### `kills`：打死生物的掉落（每種可另設）
砲塔打死的怪物、動物、其他生物要不要掉物品和經驗，分開設定。

### `damage-numbers`：傷害飄字
打中、爆擊、補血、沒打中、被盾牌擋、砲塔被打、無人機被打都會飄字，每一種都能關。
可以設定只給主人和被打的人看。字的樣式在語言檔的 `numbers`。

### `animations`：轉頭動畫
砲塔上面有一個會轉向目標的「頭」：放下時會面對放置的玩家（對齊八個方向），鎖定目標時跟著目標轉（`turn-ticks`，預設 `4`），
目標消失 `idle-after-seconds` 秒（預設 `3`）後轉回放下時的方向並左右掃視（`sweep-degrees: 90`，也就是左右各 45 度、`0` 為關閉，
每來回一趟 `sweep-seconds: 8` 秒）。`siege-pitch`（預設 `-35`）決定攻城砲塔射擊時抬多高。
頭用什麼物品、多大，寫在 `turrets/*.yml` 的 `head`。`height: 1.65`、`scale: 1.0`（預設）時，材質包會把內建砲塔顯示成
大砲塔，裝甲把方塊整個包住；上半部也能右鍵，而且上面那格要空著才能放。改成別的高度或大小，就只會在原本的方塊上顯示
砲身和轉座。沒裝材質包的玩家看到的是方塊加上面的物品。
整個關掉的話砲塔上面就沒有頭，也沒有裝甲。

### `drones`：這台伺服器的無人機
這台伺服器能不能叫出無人機（`enabled`；關掉時玩家的無人機在其他伺服器照常能用）、哪些世界可以放出無人機、
主人上線時要不要把原本放出來的無人機叫回來（`resume-on-join`）、離原地多遠無人機才跟上（`follow`）、無人機被打多久才算一次（`hit-cooldown-ticks`）、
無人機遙控器（物品、距離、每個動作扣多少耐久），以及追擊時繞著目標飛的圈。另外還有：全伺服器同時出動的上限
（`max-out`）、靠權限給的群組（`permission-groups`）、副手交換鍵（`hotkey`）、血量和彈藥提醒（`warnings`）、擊殺訊息、
攻擊玩家時要不要預設只打先動手的（`peacekeeping-default`）、被激怒前不打的生物（`spare-calm`）、多久忘記一場戰鬥（`guard.forget-seconds`，預設 `15`）和無人機修理（`repair`）。被打的聲音（`hit-sound`、`hit-volume`、
`hit-pitch`）和被摧毀時的效果（`on-destroy.effect`、`on-destroy.sound`）用法和 `health:` 底下同名的設定一樣；`""`
表示不出聲，`effect: false` 會把爆炸特效和爆炸聲一起關掉。見[無人機](#無人機)。

### `guns`：手持武器

槍械開關、友軍傷害、射手打中時聽到的提示音（`hit-sounds`，預設開啟）、爆炸破壞方塊、空中慢速投射物上限、
打到不同部位的傷害、彈匣耐久條（`ammo-bar`）、磨損總開關（`durability.enabled`）、修理（`repair.price-share`）、
雙持、瞄準鏡怎麼放大，以及資源包。
見[槍械](#槍械)。

### `menus.yml`
每一頁的排法都一樣：最上面一排是這一頁的主題（或分頁），中間是按鈕或清單，最下面一排左邊是返回和主選單、中間是
翻頁、右邊是這一頁專用的按鈕。

- 最上面的 `icons:` 列出按鈕共用的每個圖示是什麼物品，改一個地方，每一頁都會跟著變。
- 每一頁可以設定：上下兩排的玻璃片（`header`、`footer`）、所有空格的玻璃片（`filler`），以及裝了資源包的玩家看到的
  背景（`background`）。
- 每個按鈕可以設定：放哪一格（`slot`，從 0 開始、一排 9 格）、用哪個圖示（`icon`，不同狀態可以另外設，例如
  `icon-max`、`icon-denied`）或自己指定物品（`material`）；`switch: true` 會在圖示下面畫一條線，打開時是綠色；
  不想要的按鈕加 `hidden: true`。按鈕上的文字在語言檔的 `menu:` 底下。

---

## 選單和商店

玩家只要記一個指令：`/ars`。其他都能從選單做到（`/ars shop` 和 `/drone` 是直接打開其中一頁的捷徑）。每一頁都有
**返回**（回到你剛才那一頁）和**主選單**兩個按鈕。

**第一頁**（`/ars`）可以走到：

- **你的砲塔**：列出你的每座砲塔，寫著世界和座標、離你多遠、在哪個方向，以及等級、血量和彈藥。近的排前面，再來是
  其他世界，最後是共用資料庫的其他伺服器。點一下會把位置傳到聊天欄，走過去的路上還看得到。單座砲塔的選單要右鍵它的
  方塊打開。
- **你的無人機**：放出、收回，或打開某一台的頁面。
- **商店**。
- **設定**：一次開關你的全部砲塔、改它們的攻擊對象、讓它們都信任某個玩家；無人機好友名單；以及你有沒有裝槍械材質包。
- **管理**（有權限的人才看得到）：給槍械、砲塔、無人機和彈藥；所有人的砲塔（傳送、移除、等級、彈藥、血量）；玩家的
  無人機（解鎖、上鎖、等級、群組）；赦免玩家；插件狀態、材質包和重新載入。每個按鈕需要的權限和對應的指令相同。

可以選不在線上的玩家時，會有一個按鈕讓你輸入名字。只有後台用的 `/ars migrate-storage` 沒有按鈕。

**商店**（`/ars shop`，或選單裡的商店按鈕）上方有四個分頁。目前這一頁的按鈕下面有綠線，返回按鈕回到你打開商店前的那一頁。

| 分頁 | 指令 | 賣什麼 | 價格寫在哪 |
| --- | --- | --- | --- |
| 槍械 | `/ars shop guns` | 槍，以及修理手上的槍 | `guns/*.yml` 的 `shop:` |
| 砲塔 | `/ars shop turrets` | 1 級砲塔 | `turrets/*.yml` 的 `shop:` |
| 無人機 | `/ars shop drones` | 無人機種類 | `drones/*.yml` 的 `shop:` |
| 彈藥 | `/ars shop ammo` | 槍械、砲塔、無人機用的彈藥 | `ammo.yml` 每種彈藥的 `shop:` |

`/ars shop` 會打開第一個有的分頁。槍械或無人機功能關閉時（`guns.enabled`、`drones.enabled`），它的分頁會隱藏；
彈藥照樣販售，因為砲塔也要用。

砲塔檔案裡有 `shop:` 區塊才會販售，例如：

```yaml
shop:
  enabled: true
  cost: {money: 150}
```

`cost:` 和升級價格一樣，可以收錢、收物品或兩者都收。物品欄放不下的砲塔會掉在買家腳邊。讀不懂的價格，或要收錢但沒有
Vault 和經濟插件時，就是付不了：不會因為寫錯而變成免費。關閉的砲塔種類、沒有寫 `shop:` 的種類不販售。

---

## 無人機

無人機是一顆會飛的小頭顱，待在主人身邊處理附近的目標。每種無人機在 `drones/` 有自己的檔案（外觀、飛行、血量、
每級數值），並指定 `weapons/` 裡的一種武器；所有數值都能在檔案裡改。你站著、轉頭或只走幾步時，無人機留在原地；離原地超過 3 格，它會面朝你直接靠近；超過 9 格才飛到你右邊，一路跟到你停下（`config.yml` 的 `drones.follow`）。它會繞開方塊，不會穿進去。無人機怎麼跟在你身邊、
追擊時怎麼繞著目標飛，寫在種類檔的 `flight:`。

| 無人機（`drones/`） | 做什麼 | 彈藥（`ammo.yml`，每發消耗） |
|---|---|---|
| `machine_gun` | 對一個目標快速瞬間射擊 | `rifle-round`（1） |
| `laser` | 大約每秒一道瞬間雷射 | `energy-cell`（1） |
| `healing` | 治療你、無人機好友和你的寵物（最缺血的先）；不攻擊 | `energy-cell`（1） |
| `mortar` | 高拋砲彈落到目標原本站的地方；可能讓玩家震盪 | `heavy-shell`（1） |
| `faf_missile` | 會追著目標飛、打到才爆炸的飛彈 | `rocket`（1） |
| `shield_generator` | 有東西打你時擋下這次傷害的 25%，之後休息 8 秒（3 級是 50%、4 秒） | `energy-cell`（2） |

七種彈藥都是有標記的物品（用 `/ars give <玩家> ammo <種類>` 或 `/ars turret giveammo <玩家> <種類>` 給）；同材質的普通物品不算。無人機只為真的發生的事付
彈藥：射出的一發、發射出去的飛彈、真的補到血的好友、護盾真的擋下的一擊。

**怎麼取得。** 玩家在商店的無人機分頁買（`/ars shop drones`），價格寫在種類檔的 `shop:`（預設 100，透過
Vault 付錢；沒有經濟插件時只有物品價格能用）。管理員也可以用 `/ars give <玩家> drone <種類>` 直接給，離線玩家也可以：
會直接寫進資料庫。玩家如果正在另一台伺服器上，要在那一台改。

**等級和群組。** 每種無人機有 3 級。`/ars drone upgrade [種類]` 或無人機選單頁
的升級按鈕會付錢升到下一級（預設 1000、2500）。每一級都能改任何數值和頭顱外觀，也可以要求自己的權限（等級底下的
`permission:`）。種類檔的 `groups:` 能讓某個群組有自己的等級數值。玩家屬於管理員用 `/ars drone group <玩家> <群組>` 設的
群組，或 config.yml `drones.permission-groups` 列出、而且有 `ironroost.arsenal.drone.group.<群組>` 權限的群組；種類檔沒有那個
群組時用 `default`。

**選單。** 你的無人機在[主選單](#選單和商店)（`/ars`）裡。在無人機頁左鍵叫出或收起，右鍵打開那台的頁面（彈倉、
升級、修理、目標、攻擊模式）。直接右鍵自己的無人機也會打開它的頁面（手上拿著槍或無人機遙控器時，維持它們原本的功能）。打 `/drone`（或 `/ars drone`）會直接打開正在用的
那台的頁面：出動中的那台，沒有就上次用的，再沒有就第一台解鎖的，都沒有就打開商店的無人機分頁。`/drone <子指令>` 等於
`/ars drone <子指令>`。

**攻擊模式。** 每台無人機都有攻擊模式，可以在選單頁面按攻擊模式按鈕切換，或用 `/ars drone mode [種類] <alert|guard|hold>`：
- `alert`（警戒，預設）：照無人機的目標開關攻擊。
- `guard`（護主）：只打主人攻擊的對象，以及攻擊主人或主人無人機的對象。
- `hold`（停火）：不攻擊，但繼續跟著你；仍然可以用遙控器手動瞄準。

正在攻擊你或你無人機的對象最優先，再來是你正在打的，最後才是最近的。鎖定後會打到目標死亡、離開射程或躲起來為止，
只有出現攻擊你的對象時才會提前換過去。雙方超過 `drones.guard.forget-seconds` 秒（預設 `15`）沒有再交手，就會忘記這場
戰鬥。終界使者、殭屍化豬布林和豬布林在追人之前、或你和牠交手之前都不會打（`drones.spare-calm`）。

「攻擊玩家」的開關有三段：不打、只打先動手或拿著危險物品的（`/ars drone target players first`，規則在 `config.yml` 的
`peacekeeping:`）、全部都打。

**其他可以開關或調整的。**
- 副手交換鍵（F）叫出上次用的無人機或收起來（`drones.hotkey`；設 `sneak: true` 就只有蹲下時有效，其他時候 F 照常換手）。
- 無人機血量或彈藥低於設定的百分比時提醒（`drones.warnings`）。
- `/ars drone repair` 依每點血量的價格修理（預設關閉：`drones.repair`）。
- `/ars drone move` 把停著的無人機叫到身邊。
- 停住、追擊、換無人機可以收費（種類檔的 `costs:`，預設免費）。固定不動（`stationary`）的無人機不能追擊。不能追擊時不收費。
- `drones.max-out` 限制全伺服器同時出動的無人機數量（有 `ironroost.arsenal.drone.bypass.limit` 不受限）。
- 種類檔的 `commands: on-kill:` 會在無人機打死東西時用主控台執行指令（要先在 config.yml 打開 `commands`）。

**怎麼用。**
1. 把這種無人機吃的彈藥放進它的彈倉（`/drone` → 彈藥按鈕），或帶在身上打 `/ars drone load`。`/ars drone unload` 會拿回無限彈藥盒（`config.yml` 的 `ammo.take-out` 打開時也拿回彈藥）。沒彈藥就停止
   運作。
2. `/ars drone activate <種類>` 叫出無人機。它會跟著你，對付射程內的怪物；要打玩家得自己用
   `/ars drone target players on` 打開（而且那裡要允許 PvP）。治療無人機會改找受傷的自己人，護盾無人機則等有東西打你。
3. `/ars drone park` 讓它停在原地，再打一次就會繼續跟著你。`/ars drone deactivate` 收起來。停住的無人機升級後仍留在
   原地；但你傳送到遠處（16 格以上）或別的世界，或它所在的區塊卸載時，它會重新跟著你。

**無人機遙控器**（`/ars drone controller [玩家]`，管理員指令）：蹲下＋右鍵切換自動和手動瞄準；左鍵選準星
對著的生物或玩家；右鍵放掉目標；蹲下＋左鍵叫無人機追著目標打，再按一次回來。手動選的目標一樣要符合目標規則。
每個動作會扣一點耐久。

**會發生什麼事。**
- 在允許 PvP 的地方，別的玩家可以打無人機（徒手或武器、箭和其他投射物、槍）。每一下算數的攻擊都有音效，無人機上方
  飄出傷害數字；被摧毀時會有看得到、聽得到的爆炸特效（只是特效，不會傷到任何東西）。它會慢慢回血；每用掉幾發會磨損一點血（`wear-every-rounds`：機槍 1 級是 30 發）。血量歸零就被摧毀：預設會
  回到 1 級、要重新解鎖、裡面的彈藥沒了（種類檔裡的 `dead:`）。
- 主人離線、死掉或進到不允許無人機的世界時，無人機會收起來。開著 `resume-on-join` 的話，主人再上線（包括
  共用資料庫的另一台伺服器）時會自動叫回來。
- 無人機造成的傷害算是主人打的：保護插件會當成主人在打目標，擊殺算主人的，被打的生物會去追主人。
- `/ars drone trust <玩家>` 把人加進無人機好友名單：你的無人機永遠不會打他和他的寵物，治療無人機也會幫他補血。
- 迫擊砲彈和飛彈在爆炸的地方由插件自己算傷害，只打無人機在那裡可以打的對象（爆炸時重新檢查）。只有在武器檔
  開了 `break-blocks` 或 `set-fire` 時才會用伺服器自己的爆炸，而且那個爆炸不會傷人。

## 槍械

1.1.0 新增。玩家可以拿手持槍械、手榴彈和急救針。每一種都是一個物品，在 `guns/` 裡各有一個檔案；彈匣裡剩幾發
記在物品本身，所以槍械不會存進資料庫。槍械和砲塔、無人機共用同一份彈藥清單（`ammo.yml`）、同一套保護規則、同一個商店
選單和金錢設定。

### 武器一覽

| 武器（`guns/` 檔名） | 特色 | 彈匣 | 彈藥 | 耐久 |
| --- | --- | --- | --- | --- |
| 突擊步槍（`rifle`） | 全自動，F 切換成單發，1.5 倍瞄準鏡 | 30 | `rifle-round` | 3000 |
| 手槍（`pistol`） | 單發，可以雙手各拿一把 | 7 | `pistol-round` | 1500 |
| 左輪手槍（`revolver`） | 六發重彈、一發一發裝；子彈打到牆可以彈開一次；可以雙手各拿一把 | 6 | `pistol-round` | 1000 |
| 衝鋒槍（`smg`） | 全自動，F 切換成點放 | 32 | `pistol-round` | 3000 |
| 泵動霰彈槍（`shotgun`） | 一槍 10 顆彈丸，一顆一顆裝（開槍會中斷換彈） | 8 | `shotgun-shell` | 800 |
| 精確射手步槍（`marksman-rifle`） | 三發點放，F 切換成單發；子彈最多穿過兩隻生物 | 15 | `rifle-round` | 1500 |
| 狙擊槍（`sniper`） | 單發；每按一次左鍵放大一段（1.5、4、10 倍），開槍後退出瞄準 | 5 | `rifle-round`（每發 4 顆） | 500 |
| 輕機槍（`lmg`） | 全自動，大彈鏈 | 100 | `rifle-round` | 4000 |
| 火箭筒（`rocket-launcher`） | 發射火箭，落地爆炸 | 1 | `rocket` | 100 |
| 手榴彈（`grenade`） | 丟出去，會彈跳，引信燒完爆炸 | 一個物品一顆 | 不用 | — |
| 集束手榴彈（`cluster-grenade`） | 丟出去，爆炸時灑出小炸彈，一秒後再爆 | 一個物品一顆 | 不用 | — |
| 閃光彈（`flashbang`） | 丟出去，看得到爆炸的人會被致盲、暈眩，越近越久；沒有傷害 | 一個物品一顆 | 不用 | — |
| 空襲標記（`airstrike`） | 丟出去，落點周圍會落下兩波炸彈 | 一個物品一顆 | 不用 | — |
| 急救針（`stim`） | 立刻補血，並給短暫的回復和加速；滿血時不會用掉 | 一個物品一支 | 不用 | — |

**威力。** 射得快的槍每發傷害低，射得慢的每發傷害高。下表是近距離打中身體的傷害（2 = 一顆心），沒算護甲和換彈時間；
砲塔和無人機列出 1／2／3 級當比較：

| | 每發傷害 | 每秒傷害 |
| --- | --- | --- |
| 衝鋒槍／突擊步槍／輕機槍 | 4.5／7／5 | 68／70／80 |
| 手槍／左輪 | 9／18 | 30／30 |
| 精確射手步槍 | 3 發各 12 | 45 |
| 霰彈槍 | 10 顆各 5 | 71 |
| 狙擊槍 | 36 | 24 |
| 火箭筒 | 直擊 20，爆炸 30 | － |
| 機槍砲塔 | 2.5／3／3 | 13／20／30 |
| 速射砲塔 | 5／6／7（小範圍） | 8／12／17 |
| 攻城砲塔 | 20／28／36（大範圍） | 6／9／14 |
| 機槍無人機 | 1.6／1.7／1.7 | 8／11／17 |
| 雷射無人機 | 5／7／9 | 5／8／12 |
| 追蹤飛彈無人機 | 16／22／30 | 4／6／10 |
| 迫擊砲無人機 | 12／16／22 | 3／5／7 |

每個數值（傷害、射速、擴散、後座力、彈匣、換彈時間、瞄準鏡、音效、價格）都能在武器的
檔案裡改；把檔案複製一份換個檔名就是一把新武器。數值寫錯時會提示並改用安全的值；檔案沒辦法照寫的用（彈藥種類不存在、
兩個動作用同一個鍵）時，會和其他檔案一樣讓這次重新讀取不生效，槍照原本的設定繼續用（見[設定檔在哪裡、怎麼改](#設定檔在哪裡怎麼改)）。

### 按鍵

| 按鍵 | 拿著槍時 |
| --- | --- |
| 右鍵 | 開槍（全自動槍按住連射）；丟手榴彈；打急救針 |
| 左鍵 | 開鏡瞄準（再按一次退出；狙擊槍分三段放大） |
| 丟棄鍵（Q） | 換彈。手榴彈和急救針不用換彈，Q 就是照原版丟出去 |
| 換手鍵（F） | 切換射擊模式，只有多種模式的槍才會用到（突擊步槍、衝鋒槍、精確射手步槍） |

每把武器的檔案都能把這些動作換到別的鍵（`shoot.trigger`、`scope.trigger`、`reload.trigger`、`shoot.mode-trigger`，
以及切換彈藥種類用的 `reload.ammo-trigger`，預設是蹲下＋F）。同一個鍵分給兩個動作的檔案不會被載入。切換彈藥種類會清空彈匣，
自己裝進去的子彈會變回物品還給你；新槍附的那一匣可以打，但不會退回。

**槍和無人機的按鍵。** 無人機的快捷鍵是蹲下＋F。只有一種射擊模式的槍不會用到 F，拿著它時無人機快捷鍵照常能用。手上拿
突擊步槍、衝鋒槍或精確射手步槍時，蹲下＋F 會變成切換射擊模式；要叫無人機時先換成別的物品。

**雙手各拿一把槍。** 手槍和左輪手槍可以雙持（檔案裡寫了 `dual-wield: true`，任何槍的檔案都能設）。第二把槍要從背包放到
副手，因為 F 不會把槍換到另一隻手。雙持時右鍵開主手的槍、左鍵開副手的槍、Q 兩把一起換彈，兩把都不能開鏡。在
`config.yml` 把 `guns.dual-wield.enabled` 設成 `false` 可以整台伺服器關掉雙持。

### 彈藥、耐久條、磨損和槍械商店

槍裝的是共用的 `ammo.yml` 彈藥清單（見 [`ammo`](#ammo彈藥)）。一個物品就是 1 發；槍檔可以設 `reload.ammo-per-shot`
（1～64），讓彈匣裡一發消耗多個彈藥物品（狙擊槍每發消耗 4 顆 `rifle-round`）。身上帶著 `infinite-box` 時換彈不消耗彈藥；
身上的彈藥袋和彈藥箱也能直接換彈。

玩家在[商店](#選單和商店)的槍械和彈藥分頁買槍、子彈和修理（`/ars shop`；`/ars gun shop` 一樣會打開槍械分頁）。
物品與商店提示現在會顯示較完整的說明，並附上從設定檔即時讀出的數值（傷害、射速、彈匣、彈藥、耐久等，砲塔和無人機亦同）。
槍械功能關閉時彈藥照樣販售。價格寫在每把槍檔案的 `shop:` 和每種彈藥
的 `shop:`，可以收錢、收物品或兩者都收。收錢需要 Vault 和經濟插件；沒有的話用錢買的東西付不了，用物品買的照常可以。
商店收到的錢和其他商店一樣轉到 `money.income-account`。槍的檔案也可以改成每發扣錢不用子彈（`ammo: money` 加上
`reload.money-per-round`），或完全不用彈藥（`ammo: none`）；這些錢一樣照 `money` 的設定（`enabled`、`whole-amounts`、
`income-account`）。

**彈藥耐久條。** 槍械物品的耐久條用來顯示彈匣剩餘發數（滿彈為滿綠條、空彈為空；手榴彈和急救針等沒有彈匣的物品不顯示）。
`guns.ammo-bar.enabled`（預設 `true`）控制開關，`update-ticks`（預設 `1`）和 `update-ticks-without-pack`（預設 `20`，避免沒裝包時手一直晃）
控制連射時的更新頻率。如果用 `delivery: none` 且把資源包合併進伺服器資源包，請設 `guns.resource-pack.assume-loaded: true`，讓所有人都有即時更新。

**磨損與修理。** `guns.durability.enabled`（預設 `true`）是槍械磨損的總開關；設為 `false` 時不會磨損、已磨損的槍仍可開火、修理會隱藏
（之後再開回來會保留原本的磨損值）。檔案裡設了 `durability:` 的槍（內建預設見上表，`0` = 不磨損）每用一次扣一點，到 0 就不能用，但不會消失。
玩家在商店或用 `/ars gun repair` 修理：預設完整修理費用是商店金錢價格的比例 `guns.repair.price-share`（`0.5`，即半價，依缺少的耐久比例計算）；
槍檔可用 `repair-price:` 覆寫為固定價格，沒有商店金錢價格的槍則退回用 `guns.repair.money-per-health`（每點 `0.05`）。

### 資源包（槍的模型和音效）

選用資源包包含 14 款手持武器、5 款砲塔、6 款無人機的模型和原創單聲道 Vorbis 音效。
使用預設的 `custom-model-data` 模式即可，原版客戶端不需安裝模組。
選用 `item-model` 模式時，砲塔和無人機保留原版外觀，槍械模型則需要資源包。

在預設的 `sounds: both` 下，槍械以及砲塔、無人機的開火、命中和爆炸音效都會自動走資源包，玩家不再需要輸入指令：
沒裝資源包的玩家會聽到少見的原版替代音效，裝了包的玩家則由資源包將那些原版音效靜音、只聽包裡的音效。武器或單位檔案裡自訂的音效不會被改動。
如果使用 `delivery: none` 且把資源包合併進伺服器資源包，請將 `guns.resource-pack.assume-loaded` 設為 `true`，讓 Ironroost-Arsenal 把所有人視為已載入
（即時彈藥耐久條，以及 `sounds: per-player` 下的資源包音效）。伺服器自動發送時，可搭配 `required: false` 和 `sounds: per-player`，依實際載入結果分流。

**風格。** 資源包有不同風格，外觀、音效和文字都不一樣，武器的效果完全相同。`modern` 是現代軍武，`laser` 是未來能量
武器，`arcane` 是魔法法杖、魔晶和使魔。伺服器會為每種風格各產生一個 zip：`plugins/Ironroost-Arsenal/resourcepack/Ironroost-Arsenal-pack-<風格>.zip`，每次開服和
`/ars reload` 都會重新產生，每次發版也會附上。每個玩家可以各自裝喜歡的風格。

**名稱由資源包決定。** 伺服器本身只用中性的名稱，例如「連射武器」「標準彈藥」。資源包會換掉武器、彈藥、砲塔和無人機的
名稱與說明，選單、訊息和物品上都會變，並跟著每個玩家的 Minecraft 語言（內建英文和繁體中文）：同一個物品，裝 `modern`
會看到「突擊步槍」，裝 `laser` 會看到「脈衝步槍」。中性文字可以在 `lang/` 改。你在武器、砲塔、無人機或彈藥檔案裡設的 `display-name` 和
`lore`，不管裝什麼資源包都照你寫的顯示。變數和其他只能用純文字的插件拿到的是中性名稱。

**選單**也會換成該風格的背景和按鈕圖案。沒裝資源包的玩家看到同樣的排法，按鈕是一般物品。你在 `menus.yml` 換過物品的
按鈕，所有人看到的都是你選的物品。

**自訂風格**：建立資料夾 `plugins/Ironroost-Arsenal/resourcepack/styles/<id>/`，放進資源包檔案和 `style.yml`（`title`，以及用
`based-on: modern` 補上資料夾裡沒有的檔案），下次 `/ars reload` 就會產生它的 zip。

**由玩家自己安裝。** 預設（`delivery: none`）Ironroost-Arsenal 不送資源包，也不開任何連接埠。把 zip 給玩家，玩家在 Minecraft 裡打開
**選項 → 資源包 → 開啟資源包資料夾**，把 zip 放進去，再把 *Ironroost-Arsenal* 移到已選取的資源包。槍械以裝了資源包的體驗為主，
但沒裝也都能用：

- 沒裝的玩家看到的是各自不同的原版物品（突擊步槍是鐵鋤、手槍是石鋤、手榴彈是火焰彈等）和中性名稱，聽到的是原版音效。
- 裝了的玩家看到槍的模型，聽到資源包的槍聲。預設 `sounds: both` 會兩種聲音都播，資源包把槍借用的少見原版音效靜音，所以
  每個玩家只會聽到其中一種。裝了資源包的玩家在任何地方都聽不到那幾個原版音效（殭屍敲鐵門、終界龍的火球、寶庫的擋板、
  女巫丟藥水、凋零發射頭顱）。

其他送包方式（`config.yml` 的 `guns.resource-pack`；`theme` 是伺服器要送的風格）。伺服器送的包會蓋過玩家自己裝的包，
所以每個人都會是那個風格：

| `delivery` | 效果 |
| --- | --- |
| `none`（預設） | 什麼都不送。玩家自己裝 zip，或由你把裡面的檔案合併進伺服器自己的資源包 |
| `url` | 你把 zip 上傳到玩家能直接下載的地方並填 `url`，玩家進服時會收到 |
| `self-host` | Ironroost-Arsenal 用一個小網頁伺服器在 `self-host.port`（8163）提供 zip；要開放這個連接埠，在 Velocity 或 BungeeCord 後面要填 `public-address` |

放進 `plugins/Ironroost-Arsenal/resourcepack/overrides/` 的檔案會取代 `modern` 裡相同路徑的檔案，或加入新檔案；其他風格用
`overrides-laser/`、`overrides-<風格>/`。`/ars gun pack status`
顯示 zip、它的 SHA-1，以及 Ironroost-Arsenal 有送包時每個玩家有沒有載入；`/ars gun pack rebuild` 重新產生（內容有變就送新的）。

**瞄準姿勢**（`guns.aim-pose`，預設開）。開鏡時，別人（和你自己按 F5）會看到你像拿著上膛的十字弓一樣，雙手把槍舉在
前面。自己的第一人稱畫面不變，副手的物品在關鏡前不會顯示。這時槍用的是資源包的 `<模型>_raised` 模型，自己加的槍模型也要
準備一個。拿槍點擊時手臂不再揮動（自訂的近戰武器照樣會揮）。

**依動作切換的模型**（`state-models`，預設關）。打開後，手上的槍在換彈、開鏡（只在 `aim-pose: false` 時）、沒子彈或拿著衝刺時會換成另一個模型
（資源包裡內建武器共有 36 個）。預設關是因為每換一次都要改寫手上的物品，沒裝資源包的玩家每次都會看到手晃一下。所有玩家
都裝了資源包時再打開。`model-mode: item-model` 讓槍直接用資源包的模型，沒裝的玩家會看到缺模型的方塊；除非強制裝資源包，
請維持預設的 `custom-model-data`。

### 瞄準鏡和放大

`guns.zoom.method` 決定瞄準鏡怎麼放大。預設 `auto`：有裝 PacketEvents 就用它放大（最多 10 倍、不會變慢），沒有的話就讓
玩家稍微變慢來放大（最多約 1.8 倍，所以狙擊槍的 4 倍和 10 倍會停在這裡）。`/ars status` 會列出目前方式到不了的瞄準鏡。
要求夜視的瞄準鏡在開鏡時會有夜視（`guns.zoom.night-vision: false` 可以關掉）。

### 需要知道的事

- **急救針和禁止回血的插件。** 會補血的急救針在用掉之前會發出伺服器的回血事件（`EntityRegainHealthEvent`），所以戰鬥中
  禁止回血的插件攔得下來。被攔下時玩家留著急救針、不會得到任何效果，並會看到一則訊息。
- **穿透和反彈的子彈比較耗效能。** 槍檔案裡的 `pierce.entities`（最多 32）和 `ricochet.max-bounces`（最多 16）會讓每顆子彈
  飛得更遠、檢查更多東西。內建的精確射手步槍（穿 2 隻）和左輪（彈 1 次）沒問題；全自動槍設很高、又很多玩家同時開槍時，
  可能讓伺服器變慢。`max-projectiles-in-air`（200）在這裡幫不上忙，因為它只算飛得夠慢、看得到的東西：火箭、手榴彈和
  `projectile-speed` 低於 60 的槍。空中達到這個數量時，火箭和手榴彈不會發射；慢速子彈則會排隊等，排隊的也和在飛的一樣多
  時那一槍才不會發射。沒發射的那一槍什麼都不扣。
- **友軍傷害**預設關：槍不會傷到開槍者的城鎮、國家、盟友（Towny）和領地成員（Lands）、無人機好友名單上的玩家，以及開槍者
  和這些好友的寵物（`guns.friendly-fire`）。哪些城鎮和領地關係算數，由 `towny.protect-*` 和 `lands.protect-*` 決定，
  和砲塔、無人機用同一組開關。Ironroost-Arsenal 不看計分板隊伍。在關掉 PvP 的地方，槍也不會打到玩家，用的是和砲塔相同的保護插件
  掛鉤；從不能 PvP 的地方丟出的手榴彈或火箭，不管落在哪裡都不會傷到玩家。
- **槍打砲塔**：子彈打到砲塔方塊算投射物（`health.from-projectiles`，`arrows-use-own-damage` 開著時用槍本身的傷害），
  近戰武器算徒手攻擊（`health.from-players`），有傷害的爆炸算爆炸（`health.from-explosions`），不管有沒有破壞方塊。都算在開槍的人
  身上，所以 `health.who-can-damage` 會放過擁有者自己的砲塔，維和砲塔也會記住是誰攻擊。
- **爆炸不會破壞方塊**，除非打開 `guns.block-damage`。打開後只有丟的人能蓋東西的地方才會破壞，有內容物的方塊（箱子等）
  不會壞，每把槍的檔案設定方塊多久後復原。
- **多台伺服器。** 槍跟著玩家的背包同步（HuskSync 之類的插件）。玩家停火、換物品、打開背包或離線時，Ironroost-Arsenal 會把剩下的
  子彈寫回槍上，而且比 HuskSync 先啟用，確保子彈數先存好。
- **不要在同一台伺服器裝 WeaponMechanics**：兩邊會搶同樣的按鍵。裝了的話 `/ars status` 會警告。
- `guns.enabled: false` 可以整台伺服器關掉槍械；槍物品原封不動，打開後照常能用。
- **1.1.0 請以全新資料安裝**：因為彈藥種類整合為七種，1.1.0 設計為全新安裝（請先備份、刪除 `plugins/Ironroost-Arsenal` 後重新開始，
  見 `docs/release-notes/1.1.0.md`）。之後刪掉的內建槍檔案不會再被放回來。

---

## 資料儲存與多台伺服器

預設情況下，Ironroost-Arsenal 把資料存在一個檔案裡：`plugins/Ironroost-Arsenal/data/ironroost.db`（SQLite）。不用另外安裝任何東西，也不用設定。

如果要讓**代理（Velocity 或 BungeeCord）後面的多台伺服器**共用砲塔、無人機和玩家資料，改用 MySQL 或 MariaDB 資料庫。代理上不用裝任何東西。

1. 在 MySQL 或 MariaDB 上建立一個資料庫和使用者。
2. 在**每一台**伺服器的 `config.yml` 的 `storage:` 底下，把 `type` 改成 `mysql`，填好 `mysql:` 的連線設定，並給每台伺服器自己的 `server-id`（例如 `lobby`、`survival`）。
3. 把同一份 `ammo.yml`、`weapons/`、`turrets/`、`drones/`、`guns/` 複製到每台伺服器。設定檔和其他伺服器不一樣時，後台和 `/ars status` 都會提醒。
4. 重新啟動伺服器。

共用的規則：

- 砲塔屬於放置它的那台伺服器。只有那台會載入和修改它，其他伺服器只能在資料庫裡看到它。
- 玩家自己的資料（無人機、裡面的彈藥、無人機好友名單）只能由玩家所在的伺服器修改。玩家換伺服器時，新伺服器會等舊伺服器存完（通常一下子就好）。等超過 `storage.lease.wait-seconds` 秒時，會告訴玩家資料還在同步。
- 伺服器當機時，它的玩家在 `storage.lease.seconds` 秒（預設 30）後就能在別台伺服器繼續。當機前最多 `autosave-seconds` 秒（預設 5）內的變更可能遺失，例如剛用掉的彈藥。
- 兩台同時運作的伺服器不能用同一個 `server-id`。伺服器啟動時，如果它的 `server-id` 幾秒前還有人在用（常見的情況是
  主機面板在伺服器當機後馬上重開），會等最多 `storage.lease.seconds` 秒，看另一台是不是還在運作：那筆紀錄沒有更新，
  就由這台接手並啟動；有更新，這台就拒絕啟動並說明原因。等待期間伺服器的啟動會暫停。
- 資料庫沒有回應時，變更會先排隊，資料庫恢復後馬上存進去。排隊的變更太多（`storage.write-queue-limit`）時，會暫時不能放新的砲塔，直到資料庫跟上。
  從砲塔拿彈藥也會等（砲塔會先存成「彈藥已拿走」，你才拿到東西）。如果資料庫還沒恢復伺服器就關了，排隊的變更會存到
  `data/pending-writes.dat`，下次啟動時寫進資料庫；如果那段時間資料已經被更新的版本蓋過（別台伺服器或管理員改過），就不會硬蓋回去。
  如果這個檔案損壞，Ironroost-Arsenal 不會啟動（少了這些變更直接載入，可能讓已經拿出來的彈藥又回到砲塔裡）；把檔案移出 data 資料夾就能在不寫回的情況下啟動。
  如果這個檔案是存給另一個資料庫的（那段時間改了 `storage` 設定或資料表前綴），不會寫進現在的資料庫，而是改名成
  `data/pending-writes.dat.other-storage-<時間>` 保留，後台會說明怎麼寫回。

**從 SQLite 換成 MySQL。** 在沒有人上線時，從後台執行 `/ars migrate-storage sqlite mysql <伺服器名稱>`。它會把所有資料複製到 `storage.mysql` 設定的（空的）MySQL 資料庫，這台伺服器的砲塔會歸到 `<伺服器名稱>`。接著把 `type` 改成 `mysql`、`server-id` 改成 `<伺服器名稱>`，然後重新啟動。SQLite 檔案會保留。複製完到重新啟動之前不要讓玩家進服：這段時間伺服器還在用 SQLite，之後的變更不會在新資料庫裡。如果還有變更沒存好，不會進行複製。

儲存設定只在啟動時讀取：`/ars reload` 不會切換資料庫。設定有錯時（例如用 SQLite 卻填了 `server-id`，或連不上資料庫），Ironroost-Arsenal 不會啟動，後台會說明要改什麼，而不是用空的資料庫啟動。

Ironroost-Arsenal 0.1～0.3 把砲塔存在 `data/turrets.yml`。這一版第一次啟動時會把它們搬進資料庫，舊檔案改名成 `data/turrets.yml.imported` 保留。

---

## 指令

主指令是 `/arsenal`，可以簡寫成 `/ars`。`/ars help`、`/ars turret help`、`/drone help` 和 Tab 補全只列出下面前兩個
表格的指令，而且只給有權限的人看。第三個表格是舊指令，照樣能用；選單裡也做得到同樣的事。

**玩家用**

| 指令 | 用途 | 權限（預設誰有） |
| --- | --- | --- |
| `/ars` 或 `/ars menu` | 打開主選單，其他頁面都能從這裡走到 | 所有人 |
| `/ars shop [guns\|turrets\|drones\|ammo]` | 打開商店的那個分頁（不填就是第一個） | 所有人；購買另有權限 |
| `/drone` 或 `/ars drone` | 打開正在用的無人機頁面（`/drone …` = `/ars drone …`） | `ironroost.arsenal.drone.use`（所有人） |
| `/ars turret` | 列出你的砲塔（後台打是砲塔指令說明） | `ironroost.arsenal.turret.command.list`（所有人） |
| `/ars help` | 列出你能用的指令 | 所有人 |

**砲塔、無人機和管理**

| 指令 | 用途 | 權限（預設誰有） |
| --- | --- | --- |
| `/ars give <玩家> <gun\|turret\|drone\|ammo> <名稱> [數量]` | 給槍、砲塔、無人機種類（等於解鎖，不填數量）或彈藥 | 和該種類的舊指令相同：`ironroost.arsenal.gun.command.give`、`ironroost.arsenal.turret.command.give`、`ironroost.arsenal.drone.command.unlock`、`ironroost.arsenal.turret.command.giveammo` 或 `ironroost.arsenal.gun.command.giveammo`（OP） |
| `/ars turret types` | 列出所有砲塔種類 | `ironroost.arsenal.turret.command.types`（所有人） |
| `/ars turret list [玩家\|all] [頁]` | 列出砲塔 | `ironroost.arsenal.turret.command.list`（所有人）；看別人的要 `ironroost.arsenal.turret.command.list.others`（OP） |
| `/ars turret list network [頁]` | 共用資料庫的所有伺服器上的所有砲塔，連同所在伺服器 | `ironroost.arsenal.turret.command.list.others`（OP） |
| `/ars turret info [編號]` | 看一座砲塔的資料（不打編號 = 看準星對著的那座） | `ironroost.arsenal.turret.command.info`（所有人） |
| `/ars turret setlevel [編號] <等級>` | 直接設定砲塔等級（不用付錢）；不填編號就是眼前那座 | `ironroost.arsenal.turret.command.setlevel`（OP） |
| `/ars turret setammo [編號] <發數>` | 直接設定砲塔彈藥（這樣給的不能拿出來）；不填編號就是眼前那座 | `ironroost.arsenal.turret.command.setammo`（OP） |
| `/ars turret sethealth [編號] <血量\|full>` | 直接設定砲塔血量；不填編號就是眼前那座 | `ironroost.arsenal.turret.command.sethealth`（OP） |
| `/ars turret tp <編號>` | 傳送到砲塔 | `ironroost.arsenal.turret.command.tp`（OP） |
| `/ars turret remove [編號]` | 管理員移除砲塔 | `ironroost.arsenal.turret.command.remove`（OP） |
| `/ars turret pardon <玩家>` | 原諒玩家：維和砲塔不再因為他先前動手而打他 | `ironroost.arsenal.turret.command.pardon`（OP） |
| `/ars drone list [玩家]` | 看玩家的無人機 | `ironroost.arsenal.drone.use`；看別人的要 `ironroost.arsenal.drone.command.list.others`（OP） |
| `/ars drone unlock <玩家> <種類>` / `lock <玩家> <種類>` | 幫玩家解鎖或鎖上某種無人機（離線也可以） | `ironroost.arsenal.drone.command.unlock`（OP） |
| `/ars drone setlevel <玩家> <種類> <等級>` | 直接設定玩家無人機的等級（免費） | `ironroost.arsenal.drone.command.setlevel`（OP） |
| `/ars drone group <玩家> <群組>` | 把玩家放進無人機群組（`default` 是移出） | `ironroost.arsenal.drone.command.group`（OP） |
| `/ars drone prune` | 清掉世界裡沒有對應無人機的殘留身體 | `ironroost.arsenal.drone.command.prune`（OP） |
| `/ars drone controller [玩家]` | 給無人機遙控器 | `ironroost.arsenal.drone.command.controller`（OP） |
| `/ars gun pack [status\|rebuild]` | 查看槍械資源包和誰載入了，或重新產生 | `ironroost.arsenal.gun.command.pack`（OP） |
| `/ars reload` | 重新讀取所有設定（包含槍的檔案） | `ironroost.arsenal.turret.command.reload`（OP） |
| `/ars status` | 版本、儲存方式、資料庫連線、共用資料庫的其他伺服器、偵測到哪些選配插件 | `ironroost.arsenal.command.status`（OP） |
| `/ars migrate-storage sqlite mysql <伺服器名稱>` | 把所有資料從 SQLite 複製到 MySQL／MariaDB（只能在後台、沒有人上線時） | 後台 |

**舊指令（照樣能用）**

| 指令 | 用途 | 權限（預設誰有） |
| --- | --- | --- |
| `/ars turret help` | 列出你能用的指令 | `ironroost.arsenal.turret.command.help`（所有人） |
| `/ars ammo` | 列出彈藥種類和每件值幾發 | 所有人 |
| `/ars turret trust <玩家> [編號\|all]` | 把人加進信任名單（`all` = 你所有的砲塔；對方不用在線上，但要來過伺服器） | `ironroost.arsenal.turret.command.trust`（所有人） |
| `/ars turret untrust <玩家> [編號\|all]` | 從信任名單移除 | `ironroost.arsenal.turret.command.untrust`（所有人） |
| `/ars turret trusted [編號]` | 看信任名單 | `ironroost.arsenal.turret.command.trusted`（所有人） |
| `/ars turret give <玩家> <種類> [數量] [等級]` | 給砲塔物品（可以直接給高等級的） | `ironroost.arsenal.turret.command.give`（OP） |
| `/ars turret giveammo <玩家> <彈藥> [數量]` | 給彈藥（彈藥代號是 `ammo.yml` 裡的種類） | `ironroost.arsenal.turret.command.giveammo`（OP） |
| `/ars drone activate <種類>` | 叫出無人機 | `ironroost.arsenal.drone.use`（所有人） |
| `/ars drone deactivate` | 收起無人機 | `ironroost.arsenal.drone.use`（所有人） |
| `/ars drone park` | 讓無人機停在原地，或再跟著你 | `ironroost.arsenal.drone.use`（所有人） |
| `/ars drone load [種類]` / `unload [種類]` | 把身上的彈藥放進去，或拿回無限彈藥盒（打開 `ammo.take-out` 時也拿回彈藥） | `ironroost.arsenal.drone.use`（所有人） |
| `/ars drone info` | 看你的無人機：等級、血量、彈藥、有沒有放出來 | `ironroost.arsenal.drone.use`（所有人） |
| `/ars drone trust <玩家>` / `untrust <玩家>` / `trusted` | 無人機好友名單（最多 100 人） | `ironroost.arsenal.drone.use`（所有人） |
| `/ars drone target <players\|monsters\|animals\|others> <on\|off> [種類]` | 選無人機要打什麼 | `ironroost.arsenal.drone.use`；打玩家還要 `ironroost.arsenal.drone.target.players`（所有人） |
| `/ars drone menu` | 自己的無人機選單頁 | `ironroost.arsenal.drone.use`（所有人） |
| `/ars drone buy <種類>` | 買一種無人機 | `ironroost.arsenal.drone.use`，加上 `ironroost.arsenal.drone.shop.<種類>` 或 `ironroost.arsenal.drone.shop.all`（所有人） |
| `/ars drone upgrade [種類]` | 付錢升到下一級 | `ironroost.arsenal.drone.upgrade`（所有人） |
| `/ars drone repair [種類]` | 付錢修理（要打開修理） | `ironroost.arsenal.drone.repair`（所有人） |
| `/ars drone move` | 把停著的無人機叫到身邊 | `ironroost.arsenal.drone.use`（所有人） |
| `/ars drone mode [種類] <alert\|guard\|hold>` | 設定無人機的攻擊模式（`alert` 警戒、`guard` 護主、`hold` 停火） | `ironroost.arsenal.drone.use`（所有人） |
| `/ars gun list` | 列出這台伺服器的槍 | `ironroost.arsenal.gun.command.list`（所有人） |
| `/ars gun shop` | 打開槍械商店（槍、子彈、修理） | `ironroost.arsenal.gun.shop`（所有人） |
| `/ars gun repair` | 修理手上磨損的槍 | `ironroost.arsenal.gun.repair`（所有人） |
| `/ars gun give <玩家> <槍> [數量]` | 給槍（彈匣裝滿） | `ironroost.arsenal.gun.command.give`（OP） |
| `/ars gun ammo <玩家> <彈藥> [數量]` | 給彈藥物品 | `ironroost.arsenal.gun.command.giveammo`（OP） |

「編號」是每座砲塔的代碼，用 `/ars turret list` 或 `/ars turret info` 看得到。只打前幾碼也可以（例如 `/ars turret info 3fa2`）。

**簡寫指令。** 在 config.yml 打開 `command-aliases` 就能用 `/st`（等於 `/ars turret`）和 `/bd`（等於 `/ars drone`）這類簡寫。
簡寫在伺服器啟動時加入；別的插件在用的名稱（已經註冊的，或寫在它的 plugin.yml 裡、即使那個插件比 Ironroost-Arsenal 晚啟動）還是歸
那個插件，會跳過並在後台提醒。如果別的插件也用了 `/ars`，`/arsenal` 一定能用。

---

## 權限

「OP」表示預設只有 OP 有；`ironroost.arsenal.admin` 也包含這些權限。用權限插件（例如 LuckPerms）可以改給任何群組。

| 權限 | 用途 | 預設 |
| --- | --- | --- |
| `ironroost.arsenal.turret.use` | 打開自己砲塔的選單、改設定 | 所有人 |
| `ironroost.arsenal.turret.place` | 放置砲塔 | 所有人 |
| `ironroost.arsenal.turret.place.all` | 放置所有種類 | 所有人 |
| `ironroost.arsenal.turret.place.<種類>` | 只能放某一種（種類檔的 `permission` 留空時就用這個） | 照 `place.all` |
| `ironroost.arsenal.turret.shop.all` | 在商店買每一種砲塔 | 所有人 |
| `ironroost.arsenal.turret.shop.<種類>` | 買某一種砲塔（設成 false 可以讓某人在商店看不到這種） | 跟著 `shop.all` |
| `ironroost.arsenal.turret.upgrade` | 升級砲塔 | 所有人 |
| `ironroost.arsenal.turret.upgrade.free` | 升級不用付任何東西 | 沒有人 |
| `ironroost.arsenal.turret.repair` | 修理砲塔（`repair.enabled` 要打開） | 所有人 |
| `ironroost.arsenal.turret.repair.free` | 修理不用付錢 | 沒有人 |
| `ironroost.arsenal.turret.ammo.infinite` | 自己的砲塔不用彈藥 | 沒有人 |
| `ironroost.arsenal.turret.ammo.infinite.toggle` | 在彈藥頁幫單一砲塔開關無限彈藥 | OP |
| `ironroost.arsenal.turret.limit.<等級名>` | 數量上限改用 `limits.tiers.<等級名>` 的數字（內建 vip、mvp、unlimited） | 沒有人 |
| `ironroost.arsenal.bypass` | 砲塔和無人機永遠不會打這個人（槍不受影響） | 沒有人 |
| `ironroost.arsenal.turret.bypass.world` | 可以在禁止的世界放砲塔 | OP |
| `ironroost.arsenal.turret.bypass.limit` | 不受數量上限 | OP |
| `ironroost.arsenal.turret.bypass.spacing` | 不受砲塔間距 | OP |
| `ironroost.arsenal.turret.bypass.towny` | 不受 Towny 放置規則 | OP |
| `ironroost.arsenal.turret.bypass.area` | 可以在別人砲塔旁邊放方塊、改地形 | OP |
| `ironroost.arsenal.drone.use` | 叫出、停放、收起自己的無人機，放彈藥，管理無人機好友名單 | 所有人 |
| `ironroost.arsenal.drone.type.all` | 使用所有已解鎖的無人機種類 | 所有人 |
| `ironroost.arsenal.drone.type.<種類>` | 使用某一種無人機（設成 false 就禁止那一種） | 照 `type.all` |
| `ironroost.arsenal.drone.target.players` | 讓自己的無人機在允許 PvP 的地方打玩家 | 所有人 |
| `ironroost.arsenal.drone.ammo.infinite.<種類>` | 那種無人機不用彈藥（還是會磨損） | 沒有人 |
| `ironroost.arsenal.drone.shop.all` | 在商店買所有種類 | 所有人 |
| `ironroost.arsenal.drone.shop.<種類>` | 買某一種（設成 false 可以不讓某人買那一種） | 照 `shop.all` |
| `ironroost.arsenal.drone.upgrade` / `ironroost.arsenal.drone.repair` | 升級／修理自己的無人機 | 所有人 |
| `ironroost.arsenal.drone.upgrade.free` / `ironroost.arsenal.drone.repair.free` | 升級／修理不用付錢 | 沒有人 |
| `ironroost.arsenal.drone.costs.free` | 停住、追擊、換無人機不用付錢（種類檔的 `costs:`） | 沒有人 |
| `ironroost.arsenal.drone.group.<群組>` | 屬於 `drones.permission-groups` 列出的群組 | 沒有人 |
| `ironroost.arsenal.drone.bypass.limit` | 到了 `drones.max-out` 還是能叫出無人機 | OP |
| `ironroost.arsenal.gun.use` | 使用槍械 | 所有人 |
| `ironroost.arsenal.gun.type.all` | 使用每一種槍 | 所有人 |
| `ironroost.arsenal.gun.type.<槍>` | 使用某一種槍（設成 false 可以禁止某一種） | 跟著 `type.all` |
| `ironroost.arsenal.gun.shop` | 在商店的槍械和彈藥分頁購買（以及 `/ars gun shop`） | 所有人 |
| `ironroost.arsenal.gun.shop.all` | 在槍械商店買每一種槍 | 所有人 |
| `ironroost.arsenal.gun.shop.<槍>` | 買某一種槍（設成 false 可以讓某人在商店看不到這種） | 跟著 `shop.all` |
| `ironroost.arsenal.gun.ammo.infinite` | 你的槍開槍不扣彈匣 | 沒有人 |
| `ironroost.arsenal.gun.repair` | 付錢修理磨損的槍 | 所有人 |
| `ironroost.arsenal.gun.repair.free` | 修槍不用付錢 | 沒有人 |
| `ironroost.arsenal.command.status` | 使用 `/ars status` | OP |
| `ironroost.arsenal.admin` | 管理員：開任何砲塔的選單、改鎖住的選項、拆任何砲塔、修任何砲塔、用所有指令 | OP |

`ironroost.arsenal.admin` **不包含** `ironroost.arsenal.bypass`、`upgrade.free`、`repair.free`、`ammo.infinite`、`drone.ammo.infinite.*`、`drone.upgrade.free`、`drone.repair.free`、`drone.costs.free`、`gun.ammo.infinite`、`gun.repair.free` 和 `limit.*`，
這些要另外給，免得管理員一不小心就不會被打、升級不用錢。

指令的權限見上一節的表格。

---

## 語言

整個伺服器用**同一種語言**，在 `config.yml` 的 `language:` 設定：

```yaml
language: zh_tw   # en_us = 英文（預設），zh_tw = 繁體中文
```

選單、聊天訊息、頭頂資訊、傷害飄字和物品名字都用這個語言，所有玩家和後台都一樣。改完打 `/ars reload`。

**改字**：所有文字都在 `lang/<代碼>.yml`。改你正在用的那個語言檔，改完 `/ars reload`。
把某一行改成 `""` 可以關掉那則訊息。你的檔案裡少了的項目，會先用同語言的內建檔案，再沒有就用英文。

**前綴與配色**：訊息前綴為 `[鐵巢]`（`<white>[<aqua>鐵巢</aqua>]</white> `，英文為 `[Ironroost]`），統一使用 `<white>` 正文、
`<yellow>` 數值、`<green>` 成功、`<red>` 失敗、`<aqua>` 標題／名稱。更新不會覆寫伺服器上既有的語言檔。

**加新語言**：把 `lang/en_us.yml` 複製成 `lang/<代碼>.yml`（例如日文 `ja_jp.yml`），翻譯引號裡的字，
把 `language:` 改成 `ja_jp`，打 `/ars reload`。不用改程式。

**每位玩家看自己的語言**：這個插件本身不做，請用 Triton 這類翻譯插件，它會幫每位玩家翻譯插件的訊息。

**語言設定改不到的地方**：

- **已經拿在手上的物品**：物品的名字是做出來那一刻寫上去的，之後換語言也不會變。
  插件是用物品裡的隱藏標記認砲塔和彈藥，所以不管名字是哪種語言都能正常使用。
- **後台紀錄和設定檔錯誤訊息**：開服和 `/ars reload` 列出的「設定檔哪裡寫錯」是英文，
  因為設定檔本身是英文，訊息裡會直接寫出設定項目的名稱，方便對照。
- **`plugin.yml` 的指令和權限說明**：是英文。`/ars turret help` 裡的說明會照語言顯示。


---

## 維和模式怎麼用

維和模式讓砲塔變成「保安」：怪物照打，但玩家只有在做壞事時才會被打。

**玩家怎麼開：** 右鍵砲塔 → 「設定」 → 點「維和模式」按鈕開或關。
（`peacekeeping.player-can-toggle` 設成 `false` 的話，只有管理員能切。）

**開了之後，玩家什麼時候會被打：**

1. **先動手的人**：最近 30 秒內（`aggression-seconds`）在砲塔射程內打了別的玩家，或打了砲塔。
   - 被打的人在 30 秒內還手，預設**不算**動手（`retaliation-counts: false`），所以受害者不會被砲塔打。
     有人打你的砲塔、你打回去，也算還手。
   - 主人和信任名單上的人敲自己的砲塔不算；砲塔會放過的 Towny 朋友（`towny.protect-*`）打到也不算。
   - 可以設定打寵物、打村民算不算動手（預設不算）。
   - `only-in-range: false` 的話，在伺服器任何地方動手都算。
2. **拿著危險物品的人**：主手或副手拿著打火石、TNT、岩漿桶、火焰彈、終界水晶、重生錨（清單可以改）。

**其他：**
- `default-on: true` 可以讓新放下的砲塔一開始就是維和模式。
- `spare-animals`、`spare-others` 可以讓維和中的砲塔也不打動物、其他生物。
- 管理員可以用 `/ars turret pardon <玩家>` 原諒某人，砲塔就不會再因為他剛才動手而打他。
- 信任名單、同城鎮（有 Towny 時）的人照樣不會被打。
- 想讓某種砲塔的維和規則不一樣，在那種的 `turrets/*.yml` 寫 `peacekeeping:` 段落覆寫。
- 想整個關掉這個功能：`peacekeeping.enabled: false`，選單上就不會有這個按鈕。

---

## 用錢升級和修理

### 要準備什麼
伺服器要裝 **Vault** 和一個**經濟插件**（任何支援 Vault 的都可以）。
砲塔插件透過 Vault 扣錢和退錢，不需要另外設定。

沒裝的話：要付錢的升級在選單上會顯示「無法使用」，不能升；修理按鈕會說明現在不能付錢。
開服時後台也會提醒你「有設定用錢，但找不到經濟插件」。

### 升級的價格
內建的砲塔和無人機升到 2 級都是 1000 元，升到 3 級是 2500 元。價格寫在 `turrets/*.yml` 或 `drones/*.yml` 那一級的 `cost:`，
可以是物品、錢或兩者都要，例如：

```yaml
levels:
  2:
    damage: 5
    cost:
      items:
        IRON_INGOT: 16
      money: 1000
```

這樣升到 2 級要 16 個鐵錠**加上** 1000 元。只寫 `money:` 就是只要錢。

**付錢的順序：** 先檢查東西和錢都夠，再扣物品，最後扣錢。如果中途有任何一步失敗，
已經扣的物品和錢會退回去，砲塔不會升級。

**價格寫錯不會變免費。** 價格裡有任何一部分讀不懂（不認得的種類，例如 `mony:`、不是數字的金額、不是物品的物品），
後台會提醒，而且在檔案改好之前那一級（或那個無人機價格）完全不能買。砲塔和無人機都一樣。

### 開啟修理
`config.yml` 的 `repair.enabled` 改成 `true`，主選單就會多一個鐵砧「修理」按鈕。
按鈕上會寫要多少錢。錢不夠修滿時，預設會用身上的錢修多少算多少（`allow-partial`）。
砲塔被打之後要等 10 秒才能修（`wait-after-damage-seconds`），打架打到一半不能一直補血。
某種砲塔想要不同價錢，在那種的 `turrets/*.yml` 寫 `repair:` 段落，例如 `money-per-health: 5`。
`money-per-health: 0` 是免費修理，不需要經濟插件。

### 錢去哪裡
錢經由 Vault 交給你的經濟插件處理。付出去的錢是消失，還是進到某個帳戶（例如伺服器國庫），由經濟插件決定。
有些經濟插件只用整數，這時請讓 `money.whole-amounts` 保持 `true`，有小數的價錢會無條件進位，
選單上顯示的就是實際要付的錢。

如果退錢真的失敗（例如經濟插件出錯），後台會印出「退錢給 誰 失敗、多少錢、請管理員手動補給」，
玩家也會收到訊息，請照後台的金額手動補給他。

---

## 怎麼自訂砲塔種類

1. 打開 `plugins/Ironroost-Arsenal/turrets/example-custom.yml`（毒液砲塔範本，每一項都有註解）。
2. **複製**這個檔案，檔名隨便取，例如 `poison.yml`。
3. 改裡面的 `id`（每種不能重複，只能用英文小寫、數字、`_`、`-`），把 `enabled` 改成 `true`。
4. 改方塊、用哪種武器和數值（不要和別種砲塔用同一種方塊）。名字和說明寫在語言檔的 `turret-types.<id>`，
   寫在你用的語言檔裡（沒寫的話會用英文的，英文也沒寫就顯示 id）。
5. 打 `/ars reload`。有寫錯的地方會在聊天室和後台列出來。
6. 用 `/ars turret give <玩家> <id>` 拿到新砲塔。

**可以改的東西（範本裡都有範例）：**

| 段落 | 內容 |
| --- | --- |
| `block`、`item-model` | 外觀：方塊、資源包模型 |
| `display-name`、`lore` | 選填。寫了的話所有人都看到這段文字，不分語言；不寫就用語言檔的 `turret-types.<id>` |
| `weapon` | 用 `weapons/` 裡的哪種武器：`machine_gun`（瞬間命中）、`rapid`（會爆炸的小砲彈）、`siege`（拋物線炸彈）、`slowness`（藥水效果）、`healing`（補血），或你自己做的武器 |
| `permission` | 放這種砲塔要的權限（留空 = `ironroost.arsenal.turret.place.<id>`） |
| `damage-type` | 傷害種類，影響護甲和死亡訊息（例如 `minecraft:magic` 會無視護甲）。沒寫就用武器的 |
| `defaults`、`player-can-change`、`allowed-priorities` | 剛放下時打誰、玩家能不能自己改 |
| `ammo` | 剛放下附幾發；要不要彈藥、吃哪些、每發用幾發沒寫就用武器的 |
| `levels` | 每一級的射程、傷害、射擊間隔、同時打幾個、命中率、彈藥上限、血量、爆擊、升級價錢（`cost:` 的 `items:` 和 `money:`）、升級要的權限。沒寫的沿用上一級 |
| `effects` | 射擊和命中的粒子、音效（沒寫就用武器的） |
| `on-hit` | 打中時的效果（藥水、著火、凍傷、擊退、拉過來、指令） |
| `head` | 砲塔頭用什麼物品、多大、多高 |
| `targeting`、`peacekeeping`、`owner-offline`、`health`、`critical`、`armor`、`kills`、`repair` | 只對這種砲塔覆寫 `config.yml` 的同名設定 |
| `placement` | 每人最多幾座這種砲塔、和別的砲塔至少隔幾格 |

改內建的五種砲塔也可以，直接改那個檔案就好。不想要某一種，把它的 `enabled` 改成 `false`
（或刪掉檔案；刪掉的內建檔案不會被補回來）。

**自己做武器**：複製 `weapons/` 裡的一個檔案，改 `id`，選一種 `behavior`（`hitscan` 瞬間命中、
`siege` 拋物線炸彈、`slowness` 打中並緩速、`healing` 幫隊友補血），再設定傷害、`cooldown-ticks`、
`accuracy`、`targeting.max-targets`、`ammo` 和 `effects`。傷害也可以寫成範圍：
`damage: {min: 1.75, max: 2.5, bonus-roll-chance: 0.45}` 是打中時造成 1.75，並有 45% 機率改成 1.75 到 2.5
之間的隨機傷害（有沒有打中由 accuracy 決定）。砲塔種類或等級只寫其中一部分（例如 `damage: {max: 6}`）時，
其餘沿用武器的值；寫成單一數字 `damage: 5` 則是固定傷害、不擲骰。然後在砲塔種類裡寫 `weapon: <id>`。
一種武器可以給很多種砲塔用，每種砲塔都能另外改它的任何數值。

---

## Placeholder（PlaceholderAPI）

裝了 PlaceholderAPI 之後，這些可以用在任何支援 placeholder 的插件（計分板、Tab 列表、聊天）。數值是從伺服器記憶體讀的，
很省資源；玩家沒叫出無人機時，無人機相關的會是空的。`turrets_total` 是在背景從資料庫數的（最多每 30 秒一次），
不會讓計分板等資料庫。

| Placeholder | 顯示 |
| --- | --- |
| `%ironroostarsenal_active%` | 叫出來的無人機的種類代碼（沒有就是空的） |
| `%ironroostarsenal_health%` / `_health_max` / `_health_percent` | 它的血量（和 `drone_health` 那幾個一樣） |
| `%ironroostarsenal_ammo%` / `_ammo_max` / `_ammo_percent` | 它的彈藥（和 `drone_ammo` 那幾個一樣） |
| `%ironroostarsenal_parked%` / `%ironroostarsenal_stationary%` | 停住時／是會固定在原地的種類時為 `true` |
| `%ironroostarsenal_group%` | 玩家的無人機群組 |
| `%ironroostarsenal_turrets_total%` | 玩家在共用同一個資料庫的所有伺服器上共有幾座砲塔 |
| `%ironroostarsenal_drone%` / `%ironroostarsenal_drone_name%` | 叫出來的無人機的種類代碼／名稱 |
| `%ironroostarsenal_drone_level%` / `%ironroostarsenal_drone_max_level%` | 它的等級／最高等級 |
| `%ironroostarsenal_drone_health%` / `_health_max` / `_health_percent` | 它的血量 |
| `%ironroostarsenal_drone_ammo%` / `_ammo_max` / `_ammo_percent` | 它的彈藥 |
| `%ironroostarsenal_drone_mode%` | `follow`（跟隨）、`park`（停住）或 `pursue`（追擊） |
| `%ironroostarsenal_drone_group%` | 玩家的無人機群組 |
| `%ironroostarsenal_drones_unlocked%` | 玩家擁有幾種無人機 |
| `%ironroostarsenal_turrets%` | 玩家在這台伺服器有幾座砲塔 |
| `%ironroostarsenal_gun%` / `%ironroostarsenal_gun_name%` | 主手那把槍的種類代號／名稱（沒拿槍時是空的） |
| `%ironroostarsenal_gun_ammo_left%` / `%ironroostarsenal_gun_magazine%` | 彈匣裡剩幾發／最多裝幾發（手榴彈和急救針：這疊有幾個／1） |
| `%ironroostarsenal_gun_ammo_type%` / `%ironroostarsenal_gun_ammo_available%` | 裝的彈藥名稱／玩家身上還能再裝幾發（不用彈藥的武器是空的） |
| `%ironroostarsenal_gun_reloading%` | 正在換彈時是 `true` |
| `%ironroostarsenal_gun_mode%` | 射擊模式，用伺服器的語言顯示 |
| `%ironroostarsenal_gun_durability%` / `_durability_max` / `_durability_percent` | 磨損程度（不會磨損的槍是空的） |

---

## 給插件開發者

其他插件可以透過 `tw.sunlittown.ironroost.api.IronroostApi.get()` 使用 Ironroost-Arsenal（把 Ironroost-Arsenal 加進 `softdepend`）：讀取
玩家的無人機、砲塔和槍、加入自己的無人機武器（`registerDroneWeapon`，實作 `tw.sunlittown.ironroost.api.weapon.CustomDroneWeapon`；
目標由 Ironroost-Arsenal 挑，武器用 `shot.fired()` 回報的每一次動作由 Ironroost-Arsenal 扣彈，傷害透過 `shot.strike` 以主人的名義造成），
以及監聽 `tw.sunlittown.ironroost.api.event` 裡的事件：放置和拆除砲塔、開火、命中、擊殺、購買無人機、升級無人機和砲塔
（購買和升級可以取消，取消就不會扣任何東西）、玩家的無人機資料載入完成，以及槍的開火、命中、擊殺和換彈（`GunShootEvent`、
`GunHitEvent`、`GunKillEvent`、`GunReloadEvent`）。外掛需要的東西都在 `tw.sunlittown.ironroost.api`
底下；其他套件是 Ironroost-Arsenal 自己的，任何版本都可能變。API 有自己的版本（`IronroostApi.VERSION`，目前 1.1，槍械是 1.1 加的）；小版本只會新增東西。
目前還沒有新增砲塔武器的 API。完整說明和範例在 [docs/API.md](docs/API.md)（英文）。

---

## 從 SunlitTurrets 或 BattleDrones 換過來

- 把 `SunlitTurrets` 和 `BattleDrones` 從 `plugins/` 資料夾移走。只要還裝著其中一個，Ironroost-Arsenal 就不會啟動。
- 不會匯入任何資料：那兩個插件的砲塔、無人機、coins 和物品都不會帶過來。
- 指令從 `/st ...` 改成 `/ars turret ...`，`/ars reload` 會重新載入全部設定。
- 權限改名：`sunlitturrets.admin` → `ironroost.arsenal.admin`、`sunlitturrets.bypass` → `ironroost.arsenal.bypass`，
  其他的 `sunlitturrets.<名稱>` 都改成 `ironroost.arsenal.turret.<名稱>`。請更新權限插件的設定。
- BattleDrones 的權限也不會沿用。下表列出每個權限在 Ironroost-Arsenal 最接近的對應。

**從 BattleDrones 換過來，玩家和服主會看到的差異**
- 火焰、閃電、火箭、傳送無人機不再內建。
- 以前開火不扣彈的無人機（雷射、迫擊砲、追蹤飛彈、護盾）現在真的會用彈藥，而且只為真的發生的事扣。
- 磨損照無人機檔案的設定運作：每 `wear-every-rounds` 發扣 1 點血。
- 射程和保護對每一發都用同一套檢查：無人機不會打超出射程、穿牆，也不會打保護插件保護的人，手動瞄準時也一樣。
- 不再有 BattleDrones 自己的 coins：價格改用 Vault 的錢、物品，或兩者都要。
- 舊的無人機物品、控制器、coins 和權限都不能用了；新的控制器用 `/ars drone controller` 拿。
- 迫擊砲彈、飛彈改用插件自己的爆炸傷害。

| BattleDrones 權限 | Ironroost-Arsenal | 說明 |
| --- | --- | --- |
| `battledrones.player.help` | 不需要 | `/ars help` 會列出你能用的指令 |
| `battledrones.player.drone`、`.activate`、`.deactivate`、`.park`、`.move` | `ironroost.arsenal.drone.use` | 預設所有人都有 |
| `battledrones.player.menu`、`battledrones.gui.menu.<種類>` | `ironroost.arsenal.drone.use`、`ironroost.arsenal.drone.type.<種類>` | `type.all` 預設所有人都有 |
| `battledrones.player.shop`、`battledrones.gui.shop.<種類>` | `ironroost.arsenal.drone.shop.all`、`ironroost.arsenal.drone.shop.<種類>` | 預設所有人都有 |
| `battledrones.gui.toggle.players` | `ironroost.arsenal.drone.target.players` | 怪物、動物和其他生物不需要權限 |
| `battledrones.gui.toggle.monsters`、`.animals` | 不需要 | |
| `battledrones.player.controller`、`.controller.follow` | 不需要 | 拿著控制器就能用，由管理員發 |
| `battledrones.bypass.controller.durability` | 沒有 | 把 `drones.controller.durability` 的數字設成 0 |
| `battledrones.bypass.ammo.<種類>` | `ironroost.arsenal.drone.ammo.infinite.<種類>` | 無人機仍會磨損 |
| `battledrones.bypass.drone-amount` | `ironroost.arsenal.drone.bypass.limit` | 對應 `drones.max-out` |
| `battledrones.bypass.activate`、`.drone-worlds.*` | 沒有 | 允許的世界在 config.yml 的 `drones.worlds` |
| `battledrones.admin.unlock`、`.lock` | `ironroost.arsenal.drone.command.unlock` | `/ars drone unlock`／`lock`，離線玩家也可以 |
| `battledrones.admin.group` | `ironroost.arsenal.drone.command.group` | |
| `battledrones.admin.prune` | `ironroost.arsenal.drone.command.prune` | |
| `battledrones.admin.give` | `ironroost.arsenal.drone.command.controller` | `/ars drone controller`；彈藥用 `ironroost.arsenal.turret.command.giveammo` |
| `battledrones.admin.reload` | `ironroost.arsenal.turret.command.reload` | `/ars reload` 會重新載入全部設定 |
| `battledrones.admin.deactivate` | 沒有 | |
| `battledrones.admin.coins` | 沒有 | 改用經濟插件 |
| `battledrones.admin.save`、`.update` | 沒有 | 資料會自動存；沒有更新檢查 |
| `battledrones.admin.message`、`.actionbar`、`.broadcast`、`.sound` | 沒有 | 改用其他插件 |
| `battledrones.*`、`battledrones.admin.*` | `ironroost.arsenal.admin` | `ironroost.arsenal.admin` 不含免費和無限彈藥的權限 |

---

## 已知限制

- 1.1.0 對砲塔、無人機和資料庫的修正，以及無人機受擊和破壞的新特效，只用自動測試驗證過，還沒在真的伺服器上試。
- 槍械（1.1.0）只用模擬的伺服器自動測試過，還沒在真的伺服器上試：遊戲裡的樣子、聲音和手感，資源包在真的客戶端上，
  PacketEvents 放大，HuskSync 跨伺服器，以及很多玩家同時開槍時伺服器的速度。實服測試清單在 `docs/real-server-test-g04.md`
  到 `-g08.md`，`docs/acceptance-1.1.md` 列出每個測試涵蓋什麼。`walkspeed` 放大方式還沒在真的客戶端試過。
- 慢速子彈不把空中的手榴彈和火箭算進 `max-projectiles-in-air`，兩種同時在空中時最多可能到上限的兩倍。
- 0.7.0（砲塔和機槍無人機）已經在真的 Paper 26.4 測試伺服器上試過。0.8.0 新加的九種無人機、0.9.0 新加的商店、
  等級、選單、placeholder 和 API，以及 1.0.0 的修改，只用模擬的伺服器自動測試（841 項全部通過），以及連真的
  MySQL 8.0.46 和 MariaDB 10.11.14 資料庫測試（各 898 項，含兩三個插件共用一個資料庫），還沒在真的伺服器上試過。
  新版本請先在測試伺服器試一輪；檢查清單在 `docs/real-server-test-m07.md`、`-m08.md`、`-m09.md`。
- 已經有 0.7.0 或 0.8.0 的 `drones/` 檔案的伺服器會保留舊檔，所以沒有無人機等級、每級的頭顱和商店價格。啟動和
  `/ars reload` 時後台會列出這些檔案；把檔案改名（自己改過的地方另外留著）再重新載入，就會拿到新檔案。
- BattleDrones 的 `ability-commands` 和 `chance-commands` 沒有搬過來，只搬了擊殺時執行的指令（無人機檔案的 `commands: on-kill:`）。
- 砲塔的傷害不算主人的攻擊（無人機的算），所以 Ironroost-Arsenal 沒有專門連接的保護插件可以取消砲塔傷害，但看不出砲塔是哪位玩家的。
- 指令簡寫（`command-aliases`）看不到 Paper 插件在程式裡註冊的指令（用 `paper-plugin.yml`、檔案裡沒寫指令的插件）；
  如果這種插件用了其中一個名稱，請把它從清單拿掉。
- 運作中的伺服器如果超過 `storage.lease.seconds` 秒沒更新它的 `server-id`（資料庫連不上或伺服器卡住），而這段時間另一台
  拿走了這個 id，前一台會在後台警告一次然後繼續運作；版號檢查會擋住兩台互相覆蓋資料，但請給每台伺服器自己的 id。
- 追蹤飛彈無人機每 tick 都會檢查目標，在大型伺服器上的負擔還沒量過。
- 迫擊砲彈、飛彈和護盾在遊戲裡的樣子和手感還沒實際看過。飛行中的投射物只用粒子顯示（沒有
  飛行的頭顱）。
- 和 Towny、WorldGuard、Lands、GriefPrevention、Vault（經濟插件）的連接只用模擬資料或它們 API 的替身測過，還沒在真的裝了這些插件的伺服器上試過。
- 攻擊有沒有被其他插件取消，是從伺服器的傷害事件讀出來的，這部分還沒在真的伺服器上確認過。
- 無人機的樣子（戴著材質頭顱的隱形小盔甲座）和飛行還沒在遊戲裡實際看過。
- 轉頭動畫、頭頂文字、飄字用的是遊戲內建的顯示實體，在不同材質包下的樣子沒有實際看過。

---

開發者資訊（編譯、程式結構、測試、發版）：[CONTRIBUTING.md](CONTRIBUTING.md)（英文）
