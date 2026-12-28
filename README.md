# Swaadh

An AI waiter for restaurants. Guests scan the QR code on their table and order from their own phone. There is nothing to install, and nothing here costs money to run.

All six steps are built: ordering, the kitchen screen, the staff app, the AI waiter, returns, complaints and ratings, and the owner's sales figures.

## Try the live demo

Swaadh runs online at **https://swaadh.vercel.app**, with a demo cafe, Matcha Meadow.

<img src="docs/matcha-meadow-qr.png" alt="QR code for table 1 at Matcha Meadow, which opens the guest app" width="320">

- **As a guest:** scan the QR code, or open [table 1's guest link](https://swaadh.vercel.app/t/5IMai-mZrooI1WVezc-iTf3YjUtBG3X8). Browse the menu, ask the AI waiter, place an order.
- **As staff or kitchen:** open https://swaadh.vercel.app, choose Staff or Kitchen, and use restaurant code `matcha-meadow`, staff PIN `1000`, kitchen PIN `2000`.

Try it with two devices: order as a guest on your phone and watch it arrive on the kitchen screen. The demo runs on free servers, so the first visit after a quiet spell can take about a minute. If the guest page says the table isn't open, sign in as staff and open table 1.

## Run it

You need Java 17 or later, Maven, and Node 22.12 or later. The whole server is Java. Node is used only while building, to turn the React screens into files a browser can read. Once built, `java -jar backend/target/swaadh.jar` runs everything without Node.

```bash
./run.sh
```

Then open <http://localhost:8090/staff>. Press Ctrl+C to stop.

| App | Address | Sign in (sample restaurant, code `swaadh-kitchen`) |
|---|---|---|
| Customer | opened by the table's QR code | none |
| Kitchen | <http://localhost:8090/kitchen> | restaurant code and PIN 1111 |
| Staff | <http://localhost:8090/staff> | restaurant code and PIN 2222 |
| Owner | <http://localhost:8090/staff>, "Owner" | the email and password under `owner` in `backend/src/main/resources/sample-data/restaurant.json` |

That owner sign-in exists only while the development PINs are in use. New restaurants are created with
"Create an account for your restaurant" on the staff sign-in screen.

## Restaurants and accounts

Any number of restaurants and cafes can use one Swaadh. Each has its own tables, QR codes, menu, PINs, orders and
figures, and can never see another's: every id a screen sends is checked against the signed-in restaurant, and
anything belonging to another restaurant is answered as "not found".

- **Owner:** signs up with name, email and password, and the restaurant's name, kind (restaurant, cafe, bar, bakery,
  food court stall, cloud kitchen), area, city, number of tables, tax rate, and staff and kitchen PINs. Owners sign
  in with email and password; passwords are stored as slow salted hashes (PBKDF2), and wrong tries are limited.
- **Staff and kitchen:** sign in with the restaurant's code (shown in Settings, for example `chai-corner`) and their
  PIN. The links in Settings fill the code in. Changing a PIN signs out every device that used the old one.
- **Settings (owner):** restaurant details and tax rate, PINs, adding tables (print their QR codes from the QR codes tab).
- **Menu (owner):** add sections and dishes by hand, or **Read a printed menu**: photograph each page and the AI reads
  dish names, prices, sections, veg or non-veg and alcohol into a list. Every line can be corrected, unticked or
  removed, and nothing is added until each ticked line has a price and veg or non-veg. A price the AI can't read is
  left empty, never guessed. Dishes added this way have no ingredients or allergens yet, so guests see "No allergens
  recorded" until the owner fills them in.

A database from before accounts keeps everything: its restaurant takes its name, tax rate and PINs from the settings
below on first start, and printed QR codes keep working.

## The AI waiter

The AI waiter runs free on this computer, using [Ollama](https://ollama.com) and the `qwen3.5:4b` model (4 GB on disk, about 4 GB of memory while in use, freed after 10 idle minutes).

```bash
OLLAMA_CONTEXT_LENGTH=8192 ollama serve   # if Ollama isn't already running
ollama pull qwen3.5:4b   # once
```

Set `OLLAMA_CONTEXT_LENGTH=8192`. The menu and the table's orders take about 3,000 tokens, and with Ollama's default room of 4,096 replies take minutes instead of about 10 seconds. (If you run the Ollama app instead, set the context length in its settings.)

If Ollama is off or the model is missing, the guest app says so. Menu, cart, ordering and Ask staff keep working.

The waiter takes the order like a person would: it helps the guest choose, adds dishes, asks how they'd like each one (less spicy, no onion, a note for the chef), suggests one side or drink, reads the whole order back with the total, and sends it to the kitchen once the guest says yes. It can also change dishes already ordered (within the kitchen's rules), call staff, and pass on returns and complaints. It can't set a price or give money back. Rules in the code also back it up:
- An order is sent only after the cart was read back to the guest in an earlier reply, the guest's next message doesn't hold back ("no", "wait", "नहीं"...), and the cart and total haven't changed since. The read-back also appears as a card listing the order exactly as the server has it, with its own Place order button.
- Options and notes are kept only when the guest's own words ask for them (checked for English, Hinglish, Hindi, Marathi and Gujarati), so one dish's wishes aren't copied onto another, and saying how a dish should be made changes it instead of adding a second one.
- Any message about allergies calls a member of staff, whatever the model replies. If the guest names a dish, the answer comes straight from the recorded ingredients and allergens, not from the model.
- A reply with a price that isn't on the menu or the bill is rewritten, or replaced.
- A reply claiming the order was sent, when it wasn't, gets a correction.

To use a hosted model later, set `AI_PROVIDER=openai`, `AI_BASE_URL`, `AI_MODEL` and `AI_API_KEY`. That works for any service with an OpenAI-style API. Nothing in the ordering code changes.

To test the waiter with 25 realistic messages (takes a few minutes; the report goes to `backend/target/waiter-eval.md`):

```bash
mvn -f backend/pom.xml test -Dtest=WaiterEvalTest -Deval=true
```

## When something goes wrong with a dish

| When | Who decides | What happens |
|---|---|---|
| Before cooking | Nobody: it's instant | The guest changes or cancels it |
| While cooking | The kitchen | No cancelling or fewer. The guest can only add (an option such as less oil, or a request such as extra chutney); the kitchen accepts or declines on the ticket |
| After serving | Staff | Return (off the bill), remake (free, back to the kitchen) or exchange (the new dish's price), from Requests |

If the guest has already paid, a return leaves a refund owed; the table can't close until staff record it. Complaints appear in Requests too, and the guest sees the reply. After paying, each phone can rate the visit once, up to 6 hours after the table closes.

## Open the guest app on a phone

1. Connect the phone to the same Wi-Fi as this computer.
2. In the staff app, tap a table, then **Open table**.
3. Scan the QR code on the screen with the phone's camera.

If the page doesn't load, allow incoming connections for Java in macOS Settings > Network > Firewall. Guest Wi-Fi networks often block phones from reaching computers. If the code shows the wrong address, start with `PUBLIC_URL=http://<your address>:8090 ./run.sh`.

## Keep it out of iCloud

Don't keep this folder in Documents or Desktop if they sync to iCloud Drive. iCloud copies build files ("MenuService 2.class"), makes reads time out, and can damage the database in `data/`. A folder such as `~/Projects/Swaadh` is safer.

## Folders

- `customer/`: the guest app
- `kitchen/`: the kitchen screen
- `staff/`: the staff and owner app
- `shared/`: small pieces all three apps use, such as the PIN screen and live updates
- `backend/`: the server, with the same split inside: `customer`, `kitchen`, `staff`, plus `ordering` for the rules

## Who can do what

- **Staff:** open and close tables, take payment by cash, card or UPI, answer guest requests, serve orders (with an ID check for alcohol), switch dishes to sold out, and print QR codes.
- **Owner:** everything staff can do, plus Settings, reading printed menus, adding and editing dishes and prices, and the Sales tab: today's sales, the last 7 or 30 days compared with the period before, average bill, busiest hours, top dishes, returns and ratings.
- **Kitchen:** set cooking times, accept or decline changes, and mark dishes sold out.

A table can close only when nothing is still cooking or waiting to be served, and the bill is settled. Guests pay at the table or the counter. Online payment can be added later as another payment method.

## Change the sample data

Edit `backend/src/main/resources/sample-data/restaurant.json`, or point `SAMPLE_DATA` at your own file (`file:/path/to/menu.json`). It loads only into an empty database. To start again, stop the app and delete the `data` folder. That erases all orders and gives every table a new QR code.

Ingredients and allergens in the sample menu are made up. Have the restaurant check every one before real use.

## Settings

Set these as environment variables: `PUBLIC_URL`, `PORT`, and `TIME_ZONE` (default `Asia/Kolkata`, where "today" starts in the owner's figures). `KITCHEN_PIN`, `STAFF_PIN`, `RESTAURANT_NAME` and `TAX_PERCENT` are used only for the first restaurant, when it is made from the sample data or an older database; after that each owner changes them in Settings.

For PostgreSQL, set `DATABASE_URL=jdbc:postgresql://host/swaadh`, `DATABASE_USER` and `DATABASE_PASSWORD`. Tables are created by the migrations in `backend/src/main/resources/db/migration`.

Before real use, change the PINs in Settings and serve the app over HTTPS.

## Owner's figures

Sales are money as recorded: payments minus refunds, by the day they were taken. A visit counts once its table is closed and it paid something; the average bill is the average of those. Top dishes leave out cancelled, returned and free remade dishes, and show revenue before tax.

## Tests

```bash
mvn -f backend/pom.xml test
```

89 tests cover restaurant accounts and keeping restaurants apart, reading printed menus, ordering, double taps on Place order, access between tables, PINs, bill totals, kitchen timing, serving and payment, returns, complaints, ratings, the owner's figures and the AI waiter's rules (with a scripted model). They use a throwaway in-memory database. To run them on PostgreSQL instead, using Docker:

```bash
docker run --rm -d --name swaadh-test-pg -e POSTGRES_HOST_AUTH_METHOD=trust -e POSTGRES_DB=swaadh -p 127.0.0.1:55432:5432 postgres:17
TEST_DATABASE_URL=jdbc:postgresql://localhost:55432/swaadh TEST_DATABASE_USER=postgres mvn -f backend/pom.xml test
docker stop swaadh-test-pg
```

Never point `TEST_DATABASE_URL` at a real database: the tests delete all orders.

## Known gaps

- Allergy answers that don't name a dish still come from the model (staff are always called). The model can also suggest a medium-spicy dish when asked for "not spicy", and sometimes adds "less oil" unasked.
- No way to delete a dish, section or table; mark a dish sold out instead.
- No "forgot password" yet: it needs email sending. An owner who forgets their password needs the database changed by hand.
- Reading printed menus was tested on one clear, printed-style photo (all 11 items read exactly, in 36 seconds). Real photos of worn, handwritten or angled menus will do worse; that is why every line is checked before it is added.
- Tested on emulated phones in Chrome, not on a real phone or a real printer.
- Online payment isn't built. The payment form records cash, card or UPI taken at the table or counter.


## Trying it on your phone

Phones only allow the microphone on https pages, so the app can also listen on an https port with a
certificate made on this Mac (Java's `keytool`, no download):

```
keytool -genkeypair -alias swaadh -keyalg EC -groupname secp256r1 -validity 365 -dname "CN=Swaadh on this Mac" \
  -ext "SAN=IP:<your Mac's Wi-Fi address>,DNS:localhost" -keystore data/phone-https.p12 -storetype PKCS12 -storepass <a password>
HTTPS_PORT=8443 HTTPS_KEYSTORE=data/phone-https.p12 HTTPS_KEYSTORE_PASSWORD=<the password> java -jar backend/target/swaadh.jar
```

Open the staff screen at `https://localhost:8443/staff` and print the QR codes from there, so they point at
`https://<Wi-Fi address>:8443`. The phone warns that the certificate isn't trusted the first time; that is expected
for a certificate you made yourself. If the Mac's Wi-Fi address changes, make a new certificate and print new codes.

## Dish photos

The owner adds a photo in Menu → Edit. The browser shrinks it to 1200 pixels before uploading; the server accepts
only real JPEG, PNG or WebP files under 2 MB (it checks the file itself) and keeps photos in the database, so a backup
has them.

## Speaking to the waiter, in other languages

Guests pick a language (Hindi, Marathi, Gujarati, Telugu, Tamil, Kannada, Malayalam, Bengali, Punjabi, Urdu, French,
German, Spanish, Italian, Arabic, Chinese, Japanese, Russian or English) and can tap the mic. Speech is turned into
text by the browser itself, which is free: Chrome sends the sound to Google and Safari to Apple to do it; Swaadh never
receives a recording. Replies can be read aloud if the phone has a voice for that language.

Limits: the small local model writes Indian languages with spelling mistakes and sometimes drifts into Hindi; a larger
model does better. The allergy and price checks work in every language on offer, but the checks that catch the model
wrongly claiming it placed an order or approved a refund only read English. The model still cannot do either.
