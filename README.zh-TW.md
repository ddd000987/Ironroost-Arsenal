# 鐵巢-軍備（Ironroost-Arsenal）

[English](README.md) | 繁體中文

> 無人機的構想來自 MathiasMC 的 [BattleDrones](https://github.com/MathiasMC/BattleDrones)，槍械是從 DeeCaaD 和 CJCrafter 的
> [WeaponMechanics](https://github.com/WeaponMechanics/WeaponMechanics)（MIT 授權）合併而來。
> 詳見[和這兩個插件的差異](#和-battledronesweaponmechanics-的差異)。

**給 Paper 26.4 伺服器用的槍械、砲塔和戰鬥無人機，一個插件全包。** 玩家可以拿槍戰鬥、架砲塔守家、帶無人機一起作戰。
三者共用同一個商店、同一套彈藥和同一套保護規則。玩家用原版 Minecraft 就能玩，想要更好的體驗可以另外裝資源包和 Fabric 模組。

> **測試版。** 第一個公開版 1.0.0 還沒推出，請先在測試伺服器試過。

<!-- Screenshot 1 (docs/images/overview.png): a player with a gun, a turret and a drone in one picture. -->

## 特色

### 槍械

<!-- Screenshot 2 (docs/images/guns.png): holding the assault rifle in first person, modern style. -->

- **17 種手持武器**：突擊步槍、手槍、左輪、衝鋒槍、霰彈槍、精確射手步槍、狙擊槍、機槍、火箭筒、會鎖定目標的導引飛彈發射器、
  四種手榴彈、空襲標記、急救針等。
- 有射擊模式、後座力、瞄準鏡、換彈、打頭打腳和耐久。
- 一把武器一個檔案，數值都能改，複製一份就能做出自己的武器。

### 砲塔

<!-- Screenshot 3 (docs/images/turrets.png): the seven turrets side by side. -->

- **7 種砲塔**，每種都有 3 級：

| 砲塔 | 做什麼 |
| --- | --- |
| 鉚釘 | 便宜的新手砲塔，直接吃普通的鐵粒和銅粒 |
| 速射 | 兩根砲管輪流開火，砲彈小範圍爆炸 |
| 機槍 | 對單一目標高速射擊 |
| 防空 | 只打空中的目標，有機槍和追蹤飛彈，還會攔截火箭 |
| 攻城 | 拋射砲彈，大範圍爆炸 |
| 冰凍 | 讓目標和周圍的敵人緩速並冰凍 |
| 治療 | 幫主人、朋友和寵物補血 |

- 右鍵砲塔就能選攻擊對象、放彈藥、升級，以及設定信任的玩家。
- 砲塔會受傷，也會被打壞。爆炸預設不破壞方塊，要自己打開。

### 無人機

<!-- Screenshot 4 (docs/images/drones.png): a drone beside its owner, shooting at a monster. -->

- **7 種無人機**：鉚釘、機槍、雷射、治療、迫擊砲、追蹤飛彈、護盾。
- 無人機跟著主人，自動攻擊附近的怪物。用控制器可以指定目標、派到別處或叫回來，也能自己手動駕駛。
- 威力、射速、射程、速度、耐久和彈藥容量可以分開升級。

### 商店和伺服器規則

<!-- Screenshot 5 (docs/images/shop.png): the shop, modern style. -->

- **單一商店**（`/ars shop`）：槍械、砲塔、無人機、彈藥各一個分頁。可以用錢（Vault）、物品或軍備券付，沒有經濟插件也能用。
  另外可以設店鋪、折扣和交易紀錄。
- **遵守你的保護插件**：Towny、WorldGuard、Lands、GriefPrevention 有裝就會自動接上。禁止 PvP 的地方不會打玩家。
- 可以設每人數量上限、禁用武器的世界和區域，以及傷害倍率。
- 預設用 SQLite，多台伺服器共用資料時可以用 MySQL／MariaDB。
- 內建英文和繁體中文。所有文字都能改，加新語言只要多一個檔案。
- 不會送出使用統計，也沒有更新檢查。

## 兩種風格

資源包決定外觀、音效和名稱。不管用哪種風格，武器的效果都一樣。

<!-- Screenshot 6 (docs/images/styles.png): the same scene in vanilla (left) and modern (right). -->

| 風格 | 樣子 |
| --- | --- |
| `vanilla` | 用原版方塊拼成的弩、發射器和魔像 |
| `modern` | 現代軍武，有自己的模型和音效 |

伺服器預設不送任何資源包，沒裝的玩家看到的是一般物品和中性的名稱。你讓伺服器送包時，送的是 `vanilla`。想要 `modern` 的玩家
自行下載安裝，而且只會改變自己的畫面。

> **給服主的提醒。** 據報導，Mojang 曾在 2023 年要求一個伺服器移除槍械內容（[PCGamesN](https://www.pcgamesn.com/minecraft/bans-guns)）。
> 要不要發送或推薦 `modern` 由你自行決定，並請自行確認伺服器符合
> [Minecraft 使用規範](https://www.minecraft.net/en-us/usage-guidelines)。
> Ironroost-Arsenal 與 Mojang、Microsoft 無關，也不保證使用後一定符合他們的規範。

## 安裝

需要 **Paper 26.4** 和 **Java 25**，其他插件都是[選配](docs/GUIDE.zh-TW.md#需要哪些插件)。

1. 到[下載頁](../../releases)下載 `Ironroost-Arsenal-<版本>.jar`，放進伺服器的 `plugins/` 資料夾。
2. （要用錢付款才需要）也裝好 Vault 和經濟插件。
3. 重開伺服器，會自動產生 `plugins/Ironroost-Arsenal/` 資料夾和所有設定檔。
4. 進遊戲試試看：
   - 砲塔：`/ars give 你的名字 turret rapid`，放下去，右鍵打開選單。
   - 槍：`/ars give 你的名字 gun rifle` 和 `/ars give 你的名字 ammo rifle-round 60`。
5. （選用）讓玩家看到模型、聽到音效，二選一：
   - 玩家自己到下載頁安裝 `Ironroost-Arsenal-pack-<風格>-<版本>.zip`。
   - 由伺服器在玩家進來時[送出 `vanilla` 資源包](docs/GUIDE.zh-TW.md#資源包槍的模型和音效)。

不要和 BattleDrones 或 WeaponMechanics 一起裝。

開服時如果設定檔有寫錯的地方，後台會列出來，插件會用預設值繼續跑。只有 `config.yml` 整個讀不了時，插件不會啟動，並說明原因。

## 怎麼用

| 指令 | 用途 |
| --- | --- |
| `/ars` | 主選單，其他功能都從這裡進去 |
| `/ars shop` | 商店 |
| `/drone` | 你的無人機頁面 |
| `/ars help` | 列出你能用的所有指令 |
| `/ars reload` | 改完設定檔後套用，不用重開伺服器 |

| 按鍵 | 拿著槍時 |
| --- | --- |
| 右鍵 | 開槍，全自動槍按住連射 |
| 左鍵 | 開鏡瞄準 |
| Q | 換彈 |
| F | 切換射擊模式 |

導引飛彈發射器不一樣：按住右鍵鎖定，再按左鍵發射。

其他內容都在**[使用手冊](docs/GUIDE.zh-TW.md)**：所有設定、[指令](docs/GUIDE.zh-TW.md#指令)、[權限](docs/GUIDE.zh-TW.md#權限)、
[自訂砲塔](docs/GUIDE.zh-TW.md#怎麼自訂砲塔種類)、多台伺服器，以及[已知限制](docs/GUIDE.zh-TW.md#已知限制)。

## 給玩家的配套模組

[鐵巢-軍備 配套模組](companion-fabric/README.zh-TW.md)是選裝的 Fabric 模組。它內建兩種風格，並加上 FPS 操作（左鍵開槍、右鍵瞄準）、
換彈鍵、平滑的放大和後座力，以及 HUD。沒裝模組的玩家照樣能在同一個伺服器玩。模組、資源包和插件請用同一個版本。

## 給插件開發者

其他插件可以讀取和修改砲塔、無人機和槍，監聽事件，也能加入自己的保護規則和無人機武器，並決定砲塔和無人機可以打誰。見 [API 說明](docs/API.md)（英文）。

## 和 BattleDrones、WeaponMechanics 的差異

**BattleDrones**：無人機的構想來自它，程式碼已重新撰寫。

- 不只有無人機：砲塔、槍械和無人機共用同一套彈藥、同一套目標規則和同一個商店。
- 只有一個指令 `/arsenal`（簡寫 `/ars`），權限都以 `ironroost.arsenal.` 開頭。
- 不會把任何使用統計送出去，也沒有更新檢查（BattleDrones 原本兩者都有）。
- 無人機用錢或物品付費，不用 BattleDrones 自己的 coins。
- 不匯入它的資料。見[從 BattleDrones 換過來](docs/GUIDE.zh-TW.md#從-battledrones-換過來)。

**WeaponMechanics**：槍械從 4.3.1 版合併而來（MIT 授權，詳見 [NOTICE](NOTICE)）。

- 是這個插件的一部分，不是獨立插件：槍械和砲塔、無人機共用彈藥、保護插件掛鉤、商店和語言檔。
- 為 Paper 26.4 重寫，不用伺服器內部程式（NMS）、Kotlin 或封包。只有超過約 1.8 倍的放大會用到 PacketEvents，而且要你有裝。
- 有自己的設定檔，WeaponMechanics 的設定檔不能直接拿來用。
- 內建 17 種武器，附原創的模型和音效。
- 後座力只會讓視角往上跳，開槍後不會自己降回來。
- 沒有帶過來的：雙持、圖案擴散、用經驗當彈藥、WorldGuard 自訂旗標，以及 WeaponMechanics 自己的指令、資料庫、統計、API 和事件
  （這裡有自己的四個槍械事件）。

## 授權

Ironroost-Arsenal、它的 Fabric 模組和資源包都是自由軟體，採用 [GPL-3.0 或更新版本](LICENSE)。你可以使用、修改和分享；
如果要分享修改過的版本，必須用同樣的授權公開原始碼。[NOTICE](NOTICE) 另外加了三項條款（以英文版為準）：

- 保留 Ironroost-Arsenal 和作者的標示。
- 不能用 Ironroost-Arsenal 的名稱或 logo 當作你自己版本的名稱或 logo。
- 只使用[公開 API](docs/API.md) 的附加插件，可以自選授權。

### 會員可以搶先使用開發版

每個正式版在推出當天就對所有人免費，沒有任何功能是會員永久專屬的。下一版還在製作時，會員可以先用它的開發版（例如
`1.1.0-dev.1`），插件、模組和資源包一起，採用[另外的授權](build-support/member/MEMBER-LICENSE.txt)。

- 會員可以用在自己的所有伺服器上，也可以把模組和資源包給自己的玩家，除此之外不能轉傳。
- 正式版推出時，它的開發版也會一起用 GPL 免費開放。
- 安全漏洞、刷物品和資料遺失的修正會直接放進免費版。
- 開發版還沒做完，可能有 bug。使用前請先備份，也不建議直接用在正式的伺服器上。資料會盡量能直接接到正式版繼續用。

---

編譯、程式結構、測試和發版：[CONTRIBUTING.md](CONTRIBUTING.md)（英文）
