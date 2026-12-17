# Testing BudDeck on the phone

What still needs a person, the buds in hand, and ears. The app on the phone runs without the
Mac (the JavaScript is bundled). If something fails, open **Device → Debug log → Share**, or
with the phone on USB run `adb logcat -s BudDeck`. Every frame sent and received is there.

Already verified on CMF Buds 2a (fw 1.0.1.60): connect, battery, noise off / noise cancelling /
transparency, all 7 EQ presets (write and read back), bass level write, reading the gesture
table, custom EQ, bass and low lag.

## M2: controls

| # | Do | Expect |
|---|---|---|
| 1 | Sound → bass switch off and on, then levels 1-5 | Bass audibly changes; no red error |
| 2 | Sound → Low lag on, play a video | Lip-sync tighter; switch stays on |
| 3 | Gestures → left triple tap → Next track. Triple-tap the left bud | Skips forward |
| 4 | Gestures → Reset both buds | Rows go back to what they were; triple tap is Previous again |
| 5 | Gestures → Copy to right bud, try the right bud, then Reset | Right bud now matches left, then back |
| 6 | Gestures → Experimental on → triple tap → Volume up | Either works, or an error and the old action comes back |
| 7 | Sound → custom EQ: Bass +6, Mid 0, Treble −6 → Apply | **Unconfirmed on 2a.** Sound gets warmer, preset shows Custom. If error or odd: Restore original EQ |
| 8 | Device → Dual connection on, then off | **Unconfirmed on 2a.** Switch follows; no error. Note what happens |
| 9 | Take the buds **out of your ears**. Device → Find my buds → Ring left → Stop | Loud tone from the left bud, then silence |

## M3: fast controls (app swiped away from recents)

| # | Do | Expect |
|---|---|---|
| 10 | Add the BudDeck noise tile to Quick Settings; tap it | Noise mode changes within about a second |
| 11 | Add the home-screen widget | Battery and noise buttons work |
| 12 | Notification buttons | Same |
| 13 | Mode tile | Lists your modes; picking one applies it |

## M4 and M5: modes and rules

| # | Do | Expect |
|---|---|---|
| 14 | Modes → Apply Gaming | Low lag on, Electronic preset, bass 4; Gaming shows ON |
| 15 | Home → tap a mode chip | Applies; chip highlights |
| 16 | Modes → Edit a mode, change it, Save; force-stop BudDeck and reopen | The change is still there |
| 17 | Add rule → App open → pick e.g. YouTube → apply Gaming. Grant Usage access when asked. Open YouTube, wait ~10 s | Gaming applies on its own |
| 18 | Change noise by hand, then open YouTube again | Nothing changes (rules pause after a manual change until the buds reconnect) |

## Done-when checks from the brief

| # | Do | Expect |
|---|---|---|
| 19 | Change a gesture, put the buds in the case, close it, take them out | BudDeck reconnects by itself; the gesture is still changed |
| 20 | Gestures → Reset both buds | The table saved on first connect comes back |

## M6 experiment (decides whether M6 is built)

Your double tap and hold is already set to **Voice assistant**.

1. Do the gesture once with the screen on. If Android asks which app to use, choose **BudDeck M6 probe → Always**.
2. Do it again with the screen **on**, then **off**, then **locked**.
3. Each time, note whether you saw "BudDeck caught the voice gesture" or your normal assistant opened.
4. Device → Debug log shows one "M6 probe" line per gesture that reached BudDeck.

If nothing reaches BudDeck, the phone sends the gesture straight to the assistant. The next
step would be the assistant role, which would replace your normal assistant, so that is your
call before anything is built.

To undo: Settings → Apps → BudDeck → Open by default → Clear defaults.
