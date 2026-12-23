# Ironroost 資源包

在 config.yml 的 guns.resource-pack.theme 填 modern 或 laser。已有設定檔只需在 resource-pack 下新增 theme。安裝新版插件後先完整重啟一次，之後用 /ir reload 切換。/ir gun pack rebuild 僅使用已讀取的設定重建。

| 設定 | 內建素材 | 自訂素材 |
| --- | --- | --- |
| modern（預設） | src/main/resources/resourcepack | plugins/Ironroost/resourcepack/overrides |
| laser | src/main/resources/resourcepack-laser | plugins/Ironroost/resourcepack/overrides-laser |

兩種版本都使用 plugins/Ironroost/resourcepack/Ironroost-pack.zip 作為目前版本的輸出路徑。切換會重建該檔，需保留兩個版本時請分別另存。每次只載入一包。delivery 預設為 none，這時玩家需自行載入。使用 url 時應同步更新下載位置的 ZIP。使用 self-host 時由插件提供目前版本。

使用預設 custom-model-data 與內建物品材質，可以在沒有包時保留原版外觀。背包物件使用獨立的 gear 路徑，普通物品保留原版外觀。自訂 item-model 優先。item-model 模式沿用原設定，由服主管理原版物品對應檔，放置後的單位仍需要對應的選擇器。選單中的無人機使用隨附設定的頭部網址辨識款式。自訂網址保留原皮膚。

雷射版僅更換視聽素材，伺服器送出的文字、武器 ID、粒子與玩法保持原設定。未針對任何平台的完整規範進行審核。

## 重建素材

使用 Python 3.11 以上、Pillow、NumPy、支援 libvorbis 的 FFmpeg。從專案根目錄執行

    python -B build-support/gun-assets/editions.py

此指令會重寫兩套內建素材、清單與 CREDITS.md。原版位置的 player_head.json 保留。舊版 generate.py、units.py、turrets.py 和 make-unit-sounds.sh 是先前的單包製作工具，重跑會覆蓋新素材。建置插件時直接使用已產生的檔案。

建置後檢查 InventoryArtTest、AssetCreditsTest、PackBuilderTest。新模型、貼圖及音效皆由 editions.py 和 synthesis.py 從零生成。
