package org.levimc.launcher.core.news;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.TextUtils;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.levimc.launcher.BuildConfig;
import org.levimc.launcher.R;
import org.levimc.launcher.ui.dialogs.CustomAlertDialog;
import org.levimc.launcher.util.TextTranslator;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public final class ChangelogManager {
    private static final String TAG = "ChangelogManager";
    private static final String PREFS = "launcher_changelog";
    private static final String KEY_LAST_SEEN_VERSION_CODE = "last_seen_version_code";
    private static final String RELEASE_API_URL =
            "https://api.github.com/repos/sharath-5br2r/LeviLaunchroid-Extra/releases/latest";
    private static final Pattern HEADING_PATTERN = Pattern.compile("^#{1,6}\\s+(.+?)\\s*#*$");
    private static final Pattern ITEM_PATTERN = Pattern.compile("^(?:[-*+]\\s+|\\d+[.)]\\s+)(.+)$");
    private static final Pattern LINK_PATTERN = Pattern.compile("\\[([^\\]]+)]\\((https?://[^)]+)\\)");
    private static final OkHttpClient HTTP_CLIENT = new OkHttpClient();

    private ChangelogManager() {
    }

    public static void showIfNeeded(Activity activity, Runnable onComplete) {
        long currentVersionCode = getCurrentVersionCode(activity);
        if (!shouldShow(activity, currentVersionCode)) {
            run(onComplete);
            return;
        }

        Request request = new Request.Builder()
                .url(RELEASE_API_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "LeviLaunchroid-Extra")
                .build();
        HTTP_CLIENT.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException error) {
                Log.e(TAG, "Could not load GitHub release notes", error);
                finishWithoutDialog(activity, onComplete);
            }

            @Override
            public void onResponse(Call call, Response response) {
                try (Response closeableResponse = response) {
                    if (!closeableResponse.isSuccessful() || closeableResponse.body() == null) {
                        Log.e(TAG, "GitHub release notes request failed: HTTP " + closeableResponse.code());
                        finishWithoutDialog(activity, onComplete);
                        return;
                    }
                    Changelog changelog = parseRelease(new JSONObject(closeableResponse.body().string()));
                    if (changelog.sections.isEmpty()) {
                        markSeen(activity, currentVersionCode);
                        finishWithoutDialog(activity, onComplete);
                        return;
                    }
                    activity.runOnUiThread(() -> {
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        showChangelog(activity, currentVersionCode, changelog, onComplete);
                    });
                } catch (Exception error) {
                    Log.e(TAG, "Could not parse GitHub release notes", error);
                    finishWithoutDialog(activity, onComplete);
                }
            }
        });
    }

    private static void showChangelog(Activity activity, long currentVersionCode,
                                      Changelog changelog, Runnable onComplete) {
        View content = LayoutInflater.from(activity).inflate(R.layout.dialog_changelog_content, null, false);
        TextView version = content.findViewById(R.id.changelog_version);
        TextView headline = content.findViewById(R.id.changelog_headline);
        TextView summary = content.findViewById(R.id.changelog_summary);
        LinearLayout sections = content.findViewById(R.id.changelog_sections);
        List<TextView> translatable = new ArrayList<>();

        version.setText(activity.getString(R.string.changelog_version, BuildConfig.VERSION_NAME));
        headline.setText(changelog.headline);
        headline.setVisibility(TextUtils.isEmpty(changelog.headline) ? View.GONE : View.VISIBLE);
        summary.setText(changelog.summary);
        summary.setVisibility(TextUtils.isEmpty(changelog.summary) ? View.GONE : View.VISIBLE);
        translatable.add(headline);
        translatable.add(summary);

        for (Section section : changelog.sections) {
            if (section == null || section.items == null || section.items.isEmpty()) continue;
            addSection(activity, sections, section, translatable);
        }

        CustomAlertDialog dialog = new CustomAlertDialog(activity)
                .setTitleText(activity.getString(R.string.changelog_title))
                .setCustomView(content)
                .setBlurBackground(true)
                .setShowCloseButton(true)
                .setOnDismissAnimationEndListener(() -> {
                    markSeen(activity, currentVersionCode);
                    run(onComplete);
                });
        dialog.setCanceledOnTouchOutside(false);
        dialog.show();
        setupTranslateButton(activity, content, translatable);
    }

    private static Changelog parseRelease(JSONObject release) {
        Changelog changelog = new Changelog();
        changelog.headline = release.optString("name", "").trim();
        if (changelog.headline.isEmpty()) {
            changelog.headline = release.optString("tag_name", "").trim();
        }

        String releaseUrl = release.optString("html_url", "");
        String body = release.optString("body", "");
        Section currentSection = null;
        StringBuilder summary = new StringBuilder();
        for (String line : body.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.equals("---")
                    || trimmed.startsWith("**Full Changelog**:")) continue;

            Matcher heading = HEADING_PATTERN.matcher(trimmed);
            if (heading.matches()) {
                currentSection = new Section();
                currentSection.title = cleanMarkdown(heading.group(1));
                changelog.sections.add(currentSection);
                continue;
            }

            Matcher itemLine = ITEM_PATTERN.matcher(trimmed);
            if (itemLine.matches()) {
                if (currentSection == null) {
                    currentSection = new Section();
                    currentSection.title = "What's Changed";
                    changelog.sections.add(currentSection);
                }
                currentSection.items.add(parseItem(itemLine.group(1), releaseUrl));
                continue;
            }

            if (currentSection == null) {
                if (summary.length() > 0) summary.append(' ');
                summary.append(cleanMarkdown(trimmed));
            } else if (!currentSection.items.isEmpty()) {
                Item lastItem = currentSection.items.get(currentSection.items.size() - 1);
                lastItem.text += " " + cleanMarkdown(trimmed);
            } else {
                currentSection.items.add(parseItem(trimmed, releaseUrl));
            }
        }

        changelog.summary = summary.toString().trim();
        changelog.sections.removeIf(section -> section.items.isEmpty());
        if (changelog.sections.isEmpty() && !changelog.summary.isEmpty()) {
            Section section = new Section();
            section.title = "Release notes";
            section.items.add(parseItem(changelog.summary, releaseUrl));
            changelog.sections.add(section);
            changelog.summary = "";
        }
        return changelog;
    }

    private static Item parseItem(String rawText, String fallbackUrl) {
        Item item = new Item();
        Matcher link = LINK_PATTERN.matcher(rawText);
        StringBuilder text = new StringBuilder();
        String url = "";
        int previousEnd = 0;
        while (link.find()) {
            text.append(rawText, previousEnd, link.start()).append(link.group(1));
            if (url.isEmpty()) url = link.group(2);
            previousEnd = link.end();
        }
        text.append(rawText.substring(previousEnd));
        item.text = cleanMarkdown(text.toString());
        item.url = url.isEmpty() ? fallbackUrl : url;
        return item;
    }

    private static String cleanMarkdown(String value) {
        return value.replace("**", "")
                .replace("__", "")
                .replace("`", "")
                .trim();
    }

    private static void finishWithoutDialog(Activity activity, Runnable onComplete) {
        activity.runOnUiThread(() -> {
            if (!activity.isFinishing() && !activity.isDestroyed()) run(onComplete);
        });
    }

    private static void setupTranslateButton(Activity activity, View content, List<TextView> translatable) {
        Button button = content.findViewById(R.id.changelog_translate);
        if ("en".equals(Locale.getDefault().getLanguage())) return;
        button.setVisibility(View.VISIBLE);
        List<String> originalTexts = new ArrayList<>(translatable.size());
        for (TextView view : translatable) originalTexts.add(view.getText().toString());
        AtomicBoolean translated = new AtomicBoolean(false);
        AtomicBoolean inFlight = new AtomicBoolean(false);
        button.setOnClickListener(v -> {
            if (!inFlight.compareAndSet(false, true)) return;
            if (!translated.get()) {
                button.setEnabled(false);
                button.setText(R.string.changelog_translating);
                List<String> texts = new ArrayList<>(translatable.size());
                for (TextView view : translatable) texts.add(view.getText().toString());
                TextTranslator.translate(texts, new TextTranslator.Callback() {
                    @Override
                    public void onDone(List<String> translatedLines) {
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        inFlight.set(false);
                        if (translatedLines.size() != translatable.size()) {
                            fail();
                            return;
                        }
                        for (int i = 0; i < translatedLines.size(); i++) {
                            translatable.get(i).setText(translatedLines.get(i));
                        }
                        translated.set(true);
                        button.setEnabled(true);
                        button.setText(R.string.changelog_show_original);
                    }

                    @Override
                    public void onError() {
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        fail();
                    }

                    private void fail() {
                        inFlight.set(false);
                        button.setEnabled(true);
                        button.setText(R.string.changelog_translate);
                        Toast.makeText(activity, R.string.changelog_translate_failed, Toast.LENGTH_SHORT).show();
                    }
                });
            } else {
                for (int i = 0; i < translatable.size(); i++) {
                    translatable.get(i).setText(originalTexts.get(i));
                }
                translated.set(false);
                inFlight.set(false);
                button.setEnabled(true);
                button.setText(R.string.changelog_translate);
            }
        });
    }

    private static void addSection(Context context, LinearLayout parent, Section section, List<TextView> translatable) {
        float density = context.getResources().getDisplayMetrics().density;
        String normalized = section.title == null ? "" : section.title.toLowerCase(java.util.Locale.ROOT);
        TextView title = new TextView(context);
        title.setText(section.title);
        title.setTextColor(context.getColor(R.color.on_surface));
        title.setTextSize(14);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        titleParams.topMargin = (int) (14 * density);
        title.setLayoutParams(titleParams);
        parent.addView(title);
        translatable.add(title);

        for (Item item : section.items) {
            if (item == null || TextUtils.isEmpty(item.text)) continue;
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, (int) (7 * density), 0, 0);

            TextView bullet = new TextView(context);
            bullet.setText("•");
            bullet.setTextColor(context.getColor(normalized.startsWith("important")
                    ? R.color.changelog_important : R.color.primary));
            bullet.setTextSize(16);
            LinearLayout.LayoutParams bulletParams = new LinearLayout.LayoutParams(
                    (int) (18 * density), LinearLayout.LayoutParams.WRAP_CONTENT);
            bullet.setLayoutParams(bulletParams);

            TextView text = new TextView(context);
            text.setText(item.text);
            text.setTextColor(context.getColor(R.color.text_secondary));
            text.setTextSize(13);
            text.setLineSpacing(0, 1.08f);
            text.setLayoutParams(new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            if (isWebUrl(item.url)) {
                text.setTextColor(context.getColor(R.color.primary));
                text.setPaintFlags(text.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
                text.setOnClickListener(view -> openUrl(context, item.url));
            }
            translatable.add(text);

            row.addView(bullet);
            row.addView(text);
            parent.addView(row);
        }
    }

    private static boolean isWebUrl(String value) {
        if (TextUtils.isEmpty(value)) return false;
        String scheme = Uri.parse(value).getScheme();
        return "https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme);
    }

    private static void openUrl(Context context, String value) {
        try {
            context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(value)));
        } catch (Exception ignored) {
        }
    }

    private static boolean shouldShow(Context context, long currentVersionCode) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.contains(KEY_LAST_SEEN_VERSION_CODE)) {
            boolean existingInstallWasUpdated = false;
            try {
                PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
                existingInstallWasUpdated = info.lastUpdateTime > info.firstInstallTime + 1000L;
            } catch (Exception ignored) {
            }
            if (!existingInstallWasUpdated) markSeen(context, currentVersionCode);
            return existingInstallWasUpdated;
        }

        long lastSeenVersionCode = prefs.getLong(KEY_LAST_SEEN_VERSION_CODE, 0L);
        if (currentVersionCode > lastSeenVersionCode) return true;
        if (currentVersionCode < lastSeenVersionCode) markSeen(context, currentVersionCode);
        return false;
    }

    private static void markSeen(Context context, long versionCode) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putLong(KEY_LAST_SEEN_VERSION_CODE, versionCode).apply();
    }

    private static long getCurrentVersionCode(Context context) {
        try {
            return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).getLongVersionCode();
        } catch (Exception ignored) {
            return BuildConfig.VERSION_CODE;
        }
    }

    private static void run(Runnable runnable) {
        if (runnable != null) runnable.run();
    }

    private static final class Changelog {
        String headline;
        String summary;
        List<Section> sections = new ArrayList<>();
    }

    private static final class Section {
        String title;
        List<Item> items = new ArrayList<>();
    }

    private static final class Item {
        String text;
        String url;
    }
}
