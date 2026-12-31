# Pocket Assistant

An Android assistant that carries out tasks from typed or spoken commands.
The AI model (Gemma 4 E2B) runs on the phone using LiteRT-LM, so requests are not sent to a cloud AI service.

This is an internship prototype, not a production app. Current version: **2.0.0**.

## Download

**[Download the latest APK](../../releases/latest)** (debug build). The AI model is not included, see [Setup](#setup).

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
| Emergency | SOS button, or "emergency": sends your location by SMS, then calls your contact |
| Web search | "What's the weather today?", "Search for train timings" (opens the browser) |
| Other apps | "Order milk on Blinkit", "Play songs on YouTube" (supported apps only) |

The app also has:

- A home screen with an SOS button and shortcuts, with "Ask anything" and "AI model" first
- A floating bubble for giving typed commands over other apps. Drag it anywhere, or to the bottom to remove it
- A notification to reopen the app or bring the bubble back. It requests a Live Update, which may show in Samsung's Now Bar
- Routing rules that send named-app requests to that app, live information to the browser and places to Maps
- A custom app icon
- Voice input in English, Hindi and Gujarati, where the phone has an offline language pack
- Spoken replies
- A permissions screen that explains each access
- Activity history, with undo for new reminders and list additions
- The last 25 chat items, saved between launches

## Requirements

- Android 12 or newer. Developed with a Samsung S24 Ultra (12 GB RAM)
- About 6 GB of free storage while importing the model
- To build from source: Android Studio, Kotlin 2.4.0, LiteRT-LM 0.20.0

## Setup

1. Install the APK, or clone the repository, open it in Android Studio and press **Run**.
2. Open the app and allow the access you want to use. Allow **Floating bubble** to use the bubble.
3. Tap **AI model**, then **Download from Hugging Face**. Download `gemma-4-E2B-it.litertlm` (about 2.6 GB).
4. Tap **Import downloaded model** and pick that file.
5. Wait for the "Ready" status.

## How it works

`text or voice → code rules or Gemma → validation → confirmation where needed → Android API or app`

Common or sensitive commands are handled by code. Other requests go to Gemma, which picks a tool.
Received messages and notifications are summarized by a model session that has no tools.

## Privacy and data

- AI processing is local. SMS, calls, maps, email and other apps still use the network.
- Saved values (chat, notes, reminders, routines, places, emergency contact, history) are encrypted with an Android Keystore key. Names of lists, routines and places are not encrypted.
- Data is kept in the app's private storage. Delete it from **Your data** inside the app.

## Known limitations

- Orders, bookings, payments and installs must be completed by the user.
- Safety checks written in code, such as asking AM or PM, understand English only.
- "When to leave" is a rough estimate without traffic.
- Expense totals depend on bank SMS wording and may be wrong.
- Links into other apps can stop working when those apps change.
- Broad permissions (SMS, call log, all files) make this unsuitable for Google Play as it is.
- Web results open in the browser and are not read back in the chat.
- The bubble has no voice button, and the phone may close it to save battery.
- The Now Bar is not guaranteed. Samsung may require "Live notifications for all apps" in Developer Options.
- No automated tests.
