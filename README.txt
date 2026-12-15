EmberTiers plugin (Paper / Spigot / Purpur, Minecraft 1.21+, Java 21)

What it does
  - Shows the player's best tier before their name in chat and in the tab list
  - Join message with their tier
  - /tier <player> shows all tiers, /tier reload (op) refreshes
  - PlaceholderAPI: %embertiers_best%, %embertiers_best_mode%, %embertiers_region%,
    %embertiers_tier_sword%, %embertiers_prefix%
  - Reads tiers from your website every 60 seconds, nothing to set up in the bot

Make the .jar (pick ONE way)

  A) No installs, free, on GitHub
     1. Make a free GitHub account, create a new repository.
     2. Upload everything in this folder (keep the .github folder).
     3. Open the Actions tab, wait for "Build jar" to finish (green check).
     4. Open that run, download "EmberTiers-jar" at the bottom, unzip it: EmberTiers.jar.

  B) On your PC
     Install Java 21 (Temurin) and Maven, open a terminal in this folder and run:
         mvn package
     The jar is in the target folder.

Install
  Put EmberTiers.jar in your server's plugins folder and restart.
  Edit plugins/EmberTiers/config.yml to change the format or show only one gamemode.
  Players use the same Minecraft name they verified in the bot.
