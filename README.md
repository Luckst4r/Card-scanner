# Card Scanner

Android app for bulk scanning sports cards and Pokemon cards (MTG later). Put the phone on a
scan stand, slide cards under it, and the app photographs each one, identifies it, and
saves it to a spreadsheet that the eBay listing step can read.

## How a scan works

1. **Hands-free capture.** The app watches the camera. When the picture changes and then
   holds still (default 0.6 s), it takes a photo. The first steady view is learned as the
   empty stand, so an empty stand is never photographed. Volume buttons and the Capture
   button also take a photo. *Undo last* removes a misfire.
2. **Storage and SKU.** Each card goes into the current box (Settings) and gets the next
   slot, so its SKU (e.g. `B003-0147`) says where it lives. Photos are named by SKU:
   `B003-0147_front.jpg`, and `B003-0147_back.jpg` if backs are on.
3. **Identification.** Photos queue up and are sent in the background (3 at a time) to
   [CardSight AI](https://cardsight.ai), so scanning never waits on the network. Results:
   - *Identified*: exact match, high confidence.
   - *Needs review*: medium/low confidence or only the set matched. The review screen
     shows the service's other candidates to pick from.
   - *No match* / *Error*: fix by hand or *Retry errors*.
4. **Review.** The Cards tab lists cards with filters and search. Tap one to correct it,
   set condition, serial number, team, and save it as checked.
5. **Export.** *Export Excel* writes `cards-YYYY-MM-DD.xlsx` (sheet `Cards`, one row per
   card). *Export photos* writes a zip of all photos. Both can be saved to Drive or the
   phone through the Android file picker.

## Pokemon cards

Pokemon cards scan the same way and can be mixed with sports cards (Settings, sport or
game: *Any*), or pick *Pokemon* for a Pokemon-only box. They are saved with category
`Pokemon`. `player_name` holds the card name (e.g. Charizard), `card_number` the printed
number (e.g. 4/102), `parallel_variation` the finish or variant (e.g. Reverse Holo), plus
`rarity` and `language` (ISO code such as `ja`). Titles follow the Pokemon style, e.g.
`Charizard 4/102 Base Set Holo Rare Pokemon`.

## Spreadsheet columns

Scanner fills: `sku, storage_location, category, sport, year, manufacturer, set_name,
card_number, player_name, team, subset_insert, parallel_variation, serial_number, rookie,
autograph, relic, condition, grading_company, grade, rarity, language, front_image, back_image,
id_confidence, needs_review, scan_status, suggested_title, catalog_card_id, scanned_at, notes`.

Left blank for the pricing and listing steps: `price_source, est_value, list_price, tier,
lot_id, ebay_offer_id, ebay_listing_id, listing_status, listed_date, sold_date,
sold_price, ebay_error`.

`condition` is one of Near Mint, Excellent, Very Good, Poor (eBay's ungraded card
descriptor). New scans default to Excellent.

## Setup

1. Install the APK (GitHub → Actions → latest *Build APK* run → `card-scanner-debug-apk`).
2. Get a CardSight API key at https://cardsight.ai (free tier: 750 calls a month) and
   paste it in Settings.
3. Set the box number, start with the stand empty, and slide cards in.

## Code map

- `scan/MotionTrigger.kt`: hands-free capture logic (pure Kotlin, unit tested).
- `scan/ScanRepository.kt`: files photos as cards and runs the identify queue.
- `identify/`: `CardIdentifier` interface and the CardSight client.
- `export/`: streaming `.xlsx` writer and the `Cards` sheet layout.
- `data/`: Room database and settings.
- `ui/`: Compose screens (Scan, Cards, Settings).

Build: `./gradlew assembleDebug`, tests: `./gradlew testDebugUnitTest` (JDK 17+, Android SDK 35).
