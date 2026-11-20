# Review booth locations

An artist might write `西あ31` in their display name and `C109 火曜日 西あ31ab` in a pinned post. gooz uses the map package's edition aliases, event dates and address rules to combine clues that agree on the day and table. Open the booth details to read the original wording. A hashtag such as `#C109` identifies the event but gives no day or booth number.

## Confirm an artist's schedule

1. Select the event, open **Booths** and edit the artist's location. The **Edition** field applies to all days for that artist at the selected event. Leave it pending if the evidence is ambiguous, or mark the information as belonging to another edition.
2. Enter a booth for each day the artist will attend. If a source omits the day, the editor suggests the currently selected day. Move the address to the correct day if needed.
3. Choose **Confirm** to save the whole schedule. Days with a booth can appear on the map and in tours. A blank day means the artist will not have a booth that day. You can save the schedule while the edition is still pending.

Importing a refreshed profile updates the source text and keeps manual corrections. Resetting a correction makes the original clues apply again. Several accounts can share a table. The editor shows the printed booth label and can store the edition's stable booth ID alongside it. [Correction model](../app/src/main/java/app/gooz/android/data/BoothCorrection.kt)
