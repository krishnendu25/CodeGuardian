# 🛡 Code Guardian — Made by Krishnendu Manna

Hello! I am Krishnendu Manna. I created **Code Guardian**. It is a plugin for Android Studio that helps you do AI code reviews very easily. 

I made this because sometimes we don't want to change our project's Gradle files or add git hooks just to get AI suggestions. With this plugin, you just install it and it works on any project you open.

## What it can do
- **Easy Sign-in**: You can use your Anthropic API key or use SSO. It saves the key safely in your IDE.
- **Quick Review**: You can review a whole file or just a small part of code you selected. Just right-click and choose "Code Guardian: Review This File".
- **Simple Findings**: It shows you what is wrong (High, Medium, or Low priority) and explains why.
- **One-Click Fix**: If the AI knows how to fix it, you can just click a "Fix" button and it changes the code for you.
- **Change Summarization**: Use the **"Recap"** button to automatically generate Conventional Commit messages, PR descriptions, and a list of affected Gradle modules from your current work.
- **Your Own Rules**: You can go to *Settings ▸ Tools ▸ Code Guardian* and write your own rules in simple English. The AI will follow them.

## Why I made this (IDE Plugin vs Gradle)
Most AI tools ask you to change your `build.gradle` files. I don't like that. This tool stays in the IDE. You don't have to change anything in your project code to use it. It works for every project you open.

## What you need
- **JDK 17**
- Android Studio (Recent version)
- Internet (to talk to Anthropic API)

## How to build it
If you want to build the plugin yourself from this code:
1. Open terminal in this folder.
2. Run this command:
   ```bash
   ./gradlew buildPlugin
   ```
3. You will find the file at: `build/distributions/code-guardian-0.1.0.zip`

## How to install it
1. In Android Studio, go to **Settings** then **Plugins**.
2. Click the **⚙ gear icon** and choose **Install Plugin from Disk…**.
3. Pick the `code-guardian-0.1.0.zip` file.
4. **Restart** Android Studio.

## How to use it
- Look for the **Code Guardian** tab on the right side of Android Studio.
- Put your API key and click **Verify & Save**.
- Open any code file, click **Review Current File**, and see the magic!
- You can change the AI rules in **Settings ▸ Tools ▸ Code Guardian** anytime.

---
*Created with care by Krishnendu Manna.*
