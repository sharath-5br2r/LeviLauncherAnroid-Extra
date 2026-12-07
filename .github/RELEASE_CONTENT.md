# GitHub release notes and launcher news

## Prepare a launcher release

The release workflow asks GitHub to generate release notes from the commits and pull requests since the previous release. The app fetches the latest release description from the GitHub Releases API for its “What’s new” dialog; no changelog file is bundled.

The version is written only in the Git tag. `app/build.gradle` turns the most recent `v...` tag into `BuildConfig.VERSION_NAME`.

## Publish launcher news

Add one new object to the beginning of `resources/launcher/news.json`. Use a permanent unique `id` and a UTC ISO-8601 timestamp. Set `important` to `true` for a highlighted card. Omit `url` or use an empty string when the card does not need a link.

```json
{
  "id": "2026-08-27-example",
  "title": "Example announcement",
  "summary": "The short text users will see in the inbox and notification.",
  "publishedAt": "2026-08-27T12:00:00Z",
  "category": "Announcement",
  "url": "https://github.com/sang765/LeviDroid-Modder/releases",
  "important": false,
  "notify": true
}
```

Then validate and publish it with normal Git commands:

```bash
python3 scripts/validate_release_content.py
git add resources/launcher/news.json
git commit -m "news: example announcement"
git push origin main
```

Confirm that the public feed opens before testing refresh in the app:

`https://raw.githubusercontent.com/sang765/LeviDroid-Modder/dev/resources/launcher/news.json`

If that URL returns `404: Not Found`, the `resources/launcher` files were not committed to `main`. Add and push them:

```bash
git add resources/launcher/news.json
git commit -m "chore: publish launcher release content"
git push origin main
```

The app checks the GitHub-hosted file when it opens and keeps an offline cache. The `publish-news.yml` workflow detects the newly added ID and sends one FCM topic message when `notify` is `true`. Editing an existing entry does not resend a notification. Add only one new news item per commit.