# Parse booth information with AI

When local rules leave a booth, day or edition unresolved, open **Settings → AI tools**. In the API settings, enter a Chat Completions-compatible endpoint, model and API key. Open **Parse booth information** and start a run when you are ready.

Each request sends the relevant display names, bios, pinned posts, available post timestamps and event dates to your configured provider. The provider may charge for these requests. gooz encrypts the API key on the device and excludes it from following-list exports and user data backups.

## How the tool identifies an edition

An artist might post `冬コミ当選` (“accepted for winter Comiket”) on November 9 without naming an edition. If the post falls between the end of the previous edition and the start of the selected event, the wording and season can support a match. The app checks the date window and the passage the model quotes from the artist's profile or post. The attendance day and booth number each need their own evidence. An announcement alone can still be kept as a clue.

## Read the run report

The tool batches accounts according to text length and the available output budget. **API responses** counts requests that have returned. **Processed accounts** counts accounts with a result. If a response is truncated, the tool can split the batch and retry, so the response count can advance before the account count. The report shows outcomes such as information added, no booth found and validation failed. It also shows token usage when the provider returns it.

Completed results stay cached if you stop a run. Updated profiles can be processed again, and you can choose to include cached accounts in a new run. Manually confirmed locations and dates take precedence over suggestions. [Review booth locations](booth-locations.md)
