# Setup prompt

Open this folder in Claude Code, Codex or Cursor on a machine with the Catalyst CLI, and paste this:

```text
Deploy this Spring Boot app to my own Catalyst by Zoho project. Read README.md and AGENTS.md first.

1. Check that the Catalyst CLI is installed and that I am logged in, and that a JDK 17 or later is there. If not, tell me what to run.
2. Show me my Catalyst projects and ask which one to use. Do not pick one yourself.
3. Run catalyst init for that project. Keep the existing catalyst.json.
4. Create the SpringNote table exactly as in README.md. If you cannot create tables, give me the steps for the console and wait. Check with me that slug is a unique column.
5. Copy spring_app/app-config.example.json to spring_app/app-config.json. Put a new random value of 64 hex characters in NOTES_API_KEY. Do not print it and do not commit the file. On Windows, change ./mvnw to mvnw.cmd in it.
6. In spring_app, run ./mvnw test. Stop if a test fails.
7. Tell me what will be deployed and where, and ask me before you run: catalyst deploy --only appsail:spring-boot-starter
8. After the deploy, call /health, then /notes without a key (it must answer 401). Then ask me before you create a test note.
9. Tell me the URL and which file holds the API key. Do not repeat the key.

If I ask you to move my own Spring Boot app, go through "Move your own Spring Boot app" in README.md point by point and show me what you would change first.
```
