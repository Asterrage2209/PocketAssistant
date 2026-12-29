# Pocket Assistant

An Android assistant that carries out tasks from typed or spoken commands.
The AI model (Gemma 4 E2B) runs on the phone using LiteRT-LM, so requests are not sent to a cloud AI service.

This is an internship prototype, not a production app.

## Download

**[Download the latest APK](../../releases/latest)** (debug build).

The APK does not include the AI model. After installing it, open the app once, then copy the model using steps 3 to 5 under [Setup](#setup). This needs a computer with `adb` and USB debugging.

## Features

| Category | Examples |
|---|---|
| Calls | "Call Rahul", "Redial", "Show my missed calls" |
| Messages and email | "Tell Rahul I will be late", "Summarize my emails" |
| Calendar | "Schedule a meeting with Priya tomorrow at 4 PM" |
| Alarms and reminders | "Wake me at 6 am", "Remind me to pay rent on the 1st at 10 am" |
| Notes and lists | "Add milk to my shopping list" |
| Phone settings | "Turn on the flashlight", "Silence my phone for one hour" |
| Files and photos | "Find my PDFs from last week" |
| Notifications and briefing | "What did I miss today?", "What does my day look like?" |
| Travel | "Take me home", "Find petrol pumps near me" |
| Expenses | "How much did I spend this week?" |
| Language help | "Translate 'I will be late' into Hindi" |
| Routines | "Add routine night", then "Start routine night" |
| Emergency | "Emergency" sends your location by SMS, then calls your contact |
| Other apps | "Order milk on Blinkit", "Play songs on YouTube" |

## Requirements

- Android 12 or newer. Developed with a Samsung S24 Ultra (12 GB RAM)
- Android Studio
- Kotlin 2.4.0, LiteRT-LM 0.20.0
- About 6 GB of free phone storage while copying the model

## Setup

1. Clone the repository and open it in Android Studio. Wait for the Gradle sync.
2. Connect your phone with USB debugging on and press **Run**.
3. Download `gemma-4-E2B-it.litertlm` from [Hugging Face](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm). The model is not included in this repository.
4. Copy the model into the app (debug builds only):

```bash
ADB=~/Android/Sdk/platform-tools/adb
$ADB push ~/Downloads/gemma-4-E2B-it.litertlm /data/local/tmp/model.litertlm
$ADB shell run-as com.example.pocketassistant mkdir -p files
$ADB shell run-as com.example.pocketassistant cp /data/local/tmp/model.litertlm files/
$ADB shell rm /data/local/tmp/model.litertlm
```

5. Close and reopen the app. Wait for the "Ready" status.

## How it works

`text or voice → code rules or Gemma → validation → confirmation → Android API or app`

Common or sensitive commands are handled by code. Other requests go to Gemma, which picks a tool.
Received messages and notifications are summarized by a model session that has no tools.

## Privacy

AI processing is local. Actions such as SMS, calls, maps and email still use the network.
Saved notes, reminders, routines and places are **not yet encrypted**.

## Known limitations

- Orders, bookings, payments and installs must be completed by the user.
- "When to leave" is a rough estimate without traffic.
- Expense totals depend on bank SMS wording and may be wrong.
- Broad permissions (SMS, call log, all files) make this unsuitable for Google Play as it is.
- No activity history with undo yet, and no automated tests.
