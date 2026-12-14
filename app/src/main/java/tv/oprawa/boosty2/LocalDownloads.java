package tv.oprawa.boosty2;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.widget.Toast;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Downloads explicitly offered by WebView. The private index contains only our numeric task IDs. */
final class LocalDownloads {
    private static final String IDS = "task_ids";
    private static final String MARK = "Загрузки Boosty 2.0";
    private static final String UNAVAILABLE = "Системный диспетчер загрузок недоступен. "
            + "Проверьте, включён ли он в настройках устройства.";
    private static final Executor IO = Executors.newSingleThreadExecutor();
    private static final Locale RU = new Locale("ru");
    private final Activity activity;
    private final Consumer<Uri> openLocal;
    private final DownloadManager manager;
    private final SharedPreferences index;
    private boolean prompting;

    LocalDownloads(Activity activity, Consumer<Uri> openLocal) {
        this.activity = activity;
        this.openLocal = openLocal;
        manager = activity.getSystemService(DownloadManager.class);
        index = activity.getSharedPreferences("private_downloads_v1", Context.MODE_PRIVATE);
    }

    private void ui(Runnable action) {
        activity.runOnUiThread(() -> {
            if (!activity.isDestroyed() && !activity.isFinishing()) action.run();
        });
    }

    private void message(String text) {
        ui(() -> Toast.makeText(activity, text, Toast.LENGTH_LONG).show());
    }

    private void background(Runnable operation) {
        if (manager == null) {
            message(UNAVAILABLE);
            return;
        }
        IO.execute(() -> {
            try {
                operation.run();
            } catch (RuntimeException ignored) {
                // Provider exceptions can contain the requested URL. Do not display or log them.
                message("Не удалось выполнить операцию. Проверьте диспетчер загрузок и место на устройстве.");
            }
        });
    }

    /** The browser's headers, referrer, user agent and cookies are intentionally never forwarded. */
    void offer(String url, String userAgent, String disposition, String mime, long length) {
        DownloadPolicy file = DownloadPolicy.check(url, disposition, mime);
        ui(() -> {
            if (prompting || !activity.hasWindowFocus()) return;
            if (!file.allowed() || length == 0) {
                message(file.allowed() ? "Сайт предложил пустой файл." : file.reason);
                return;
            }
            if (manager == null) {
                message(UNAVAILABLE);
                return;
            }
            prompting = true;
            AlertDialog dialog = new AlertDialog.Builder(activity)
                    .setTitle("Скачать на это устройство?")
                    .setMessage(file.name + "\n" + size(length)
                            + "\n\nЗагрузка пройдёт через Android без входа в аккаунт. "
                            + "Видео будет доступно в разделе «Настройки» → «Загрузки».")
                    .setNegativeButton("Отмена", null)
                    .setPositiveButton("Скачать", (d, which) -> background(() -> enqueue(url, file)))
                    .create();
            dialog.setOnDismissListener(d -> prompting = false);
            dialog.show();
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();
        });
    }

    private void enqueue(String url, DownloadPolicy file) {
        DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url).normalizeScheme())
                .setTitle(file.name)
                .setDescription(MARK)
                .setMimeType(file.mime)
                .setAllowedOverRoaming(false)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                .setDestinationInExternalFilesDir(activity, Environment.DIRECTORY_MOVIES,
                        UUID.randomUUID().toString() + "." + file.extension);
        long id = manager.enqueue(request);
        if (id <= 0) {
            message("Диспетчер Android не принял загрузку.");
            return;
        }
        Set<String> own = ids();
        own.add(Long.toString(id));
        index.edit().putStringSet(IDS, own).apply();
        message("Файл добавлен в «Загрузки».");
    }

    private Set<String> ids() {
        return new HashSet<>(index.getStringSet(IDS, Collections.emptySet()));
    }

    void show() {
        background(() -> {
            List<Item> rows = read();
            ui(() -> display(rows));
        });
    }

    private List<Item> read() {
        List<Item> rows = new ArrayList<>();
        Set<String> own = ids();
        long[] keys = new long[own.size()];
        int n = 0;
        for (String id : own) {
            try {
                long number = Long.parseLong(id);
                if (number > 0) keys[n++] = number;
            } catch (NumberFormatException ignored) {
                // Ignore invalid local records without falling back to an unfiltered query.
            }
        }
        for (int i = 0; i < n; i += 100) {
            long[] batch = Arrays.copyOfRange(keys, i, Math.min(i + 100, n));
            DownloadManager.Query query = new DownloadManager.Query().setFilterById(batch);
            try (Cursor cursor = manager.query(query)) {
                if (cursor == null) throw new IllegalStateException();
                while (cursor.moveToNext()) {
                    long id = number(cursor, DownloadManager.COLUMN_ID);
                    if (own.contains(Long.toString(id)) && MARK.equals(value(cursor, DownloadManager.COLUMN_DESCRIPTION))) {
                        rows.add(new Item(cursor, id));
                    }
                }
            }
        }
        rows.sort((a, b) -> Long.compare(b.id, a.id));
        return rows;
    }

    private static String value(Cursor cursor, String key) {
        return cursor.getString(cursor.getColumnIndexOrThrow(key));
    }

    private static long number(Cursor cursor, String key) {
        return cursor.getLong(cursor.getColumnIndexOrThrow(key));
    }

    private static String size(long bytes) {
        if (bytes < 0) return "Размер не указан";
        if (bytes < 1024) return bytes + " Б";
        if (bytes < 1024 * 1024) return String.format(RU, "%.1f КБ", bytes / 1024d);
        if (bytes < 1024 * 1024 * 1024) return String.format(RU, "%.1f МБ", bytes / 1048576d);
        return String.format(RU, "%.2f ГБ", bytes / 1073741824d);
    }

    private static final class Item {
        final long id;
        final String name, status;
        final boolean ready, running;

        Item(Cursor c, long id) {
            this.id = id;
            String title = value(c, DownloadManager.COLUMN_TITLE);
            name = DownloadPolicy.displayName(title);
            int state = (int) number(c, DownloadManager.COLUMN_STATUS);
            long total = number(c, DownloadManager.COLUMN_TOTAL_SIZE_BYTES);
            long done = number(c, DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR);
            ready = state == DownloadManager.STATUS_SUCCESSFUL;
            running = !ready && state != DownloadManager.STATUS_FAILED;
            status = switch (state) {
                case DownloadManager.STATUS_SUCCESSFUL -> "Готово  ·  " + size(total > 0 ? total : done);
                case DownloadManager.STATUS_RUNNING -> total > 0
                        ? "Загрузка  " + Math.min(100, Math.round(100d * done / total)) + "%"
                        : "Загрузка  ·  " + size(done);
                case DownloadManager.STATUS_PENDING -> "В очереди";
                case DownloadManager.STATUS_PAUSED -> "Ожидание сети или повтора";
                case DownloadManager.STATUS_FAILED -> failure((int) number(c, DownloadManager.COLUMN_REASON));
                default -> "Статус недоступен";
            };
        }

        private static String failure(int reason) {
            return switch (reason) {
                case 401, 403 -> "Нужен вход. Доступен просмотр на сайте";
                case 404, 410 -> "Файл недоступен";
                case DownloadManager.ERROR_INSUFFICIENT_SPACE -> "Недостаточно места";
                case DownloadManager.ERROR_DEVICE_NOT_FOUND -> "Хранилище недоступно";
                default -> "Не удалось скачать";
            };
        }
    }

    private void display(List<Item> items) {
        AlertDialog.Builder dialog = new AlertDialog.Builder(activity).setTitle("Загрузки")
                .setNegativeButton("Закрыть", null);
        if (items.isEmpty()) {
            dialog.setMessage("Откройте «Сайт Boosty» и нажмите «Скачать», если автор предлагает файл. "
                    + "Подтвердите загрузку на это устройство.\n\n"
                    + "Поддерживаются MP4, M4V, MKV и WebM, доступные без передачи данных входа. "
                    + "Видео, которое можно только смотреть в плеере, здесь не появится.")
                    .show();
            return;
        }
        String[] names = new String[items.size()];
        for (int i = 0; i < items.size(); i++) {
            Item item = items.get(i);
            names[i] = item.status + "    " + item.name;
        }
        AlertDialog list = dialog.setItems(names, (d, which) -> details(items.get(which)))
                .setPositiveButton("Обновить", (d, which) -> show()).show();
        list.getListView().requestFocus();
        list.getListView().setSelection(0);
    }

    private void details(Item item) {
        String action = item.ready ? "Удалить" : item.running ? "Отменить загрузку" : "Убрать из списка";
        AlertDialog.Builder dialog = new AlertDialog.Builder(activity)
                .setTitle(item.name).setMessage(item.status)
                .setNegativeButton("К списку", (d, which) -> show())
                .setOnCancelListener(d -> show())
                .setNeutralButton(action, (d, which) -> confirmRemoval(item, action));
        if (item.ready) dialog.setPositiveButton("Смотреть", (d, which) -> background(() -> open(item)));
        else dialog.setPositiveButton("Обновить", (d, which) -> show());
        AlertDialog details = dialog.show();
        details.getButton(AlertDialog.BUTTON_POSITIVE).requestFocus();
    }

    private void open(Item item) {
        if (!item.ready || !ids().contains(Long.toString(item.id))) return;
        Uri local = manager.getUriForDownloadedFile(item.id);
        if (local == null || !"content".equals(local.getScheme()) || !"downloads".equals(local.getAuthority())
                || !Long.toString(item.id).equals(local.getLastPathSegment())) {
            message("Локальный файл больше недоступен.");
            return;
        }
        try (InputStream input = activity.getContentResolver().openInputStream(local)) {
            byte[] header = new byte[12];
            int n = 0;
            while (input != null && n < header.length) {
                int count = input.read(header, n, header.length - n);
                if (count <= 0) break;
                n += count;
            }
            if (n != header.length || !DownloadPolicy.hasVideoHeader(item.name, header)) {
                message("Полученный файл не распознан как видео. Возможно, просмотр доступен только на сайте.");
                return;
            }
        } catch (IOException | SecurityException ignored) {
            message("Не удалось прочитать локальный файл.");
            return;
        }
        ui(() -> openLocal.accept(local));
    }

    private void confirmRemoval(Item item, String action) {
        String title = item.ready ? "Удалить файл с устройства?" : action + "?";
        String text = item.running ? item.name + "\n\nСкачанные данные будут удалены с устройства." : item.name;
        AlertDialog confirm = new AlertDialog.Builder(activity)
                .setTitle(title).setMessage(text)
                .setNegativeButton("Назад", (d, which) -> details(item))
                .setOnCancelListener(d -> details(item))
                .setPositiveButton(action, (d, which) -> background(() -> {
                    Set<String> own = ids();
                    if (own.remove(Long.toString(item.id))) {
                        if (manager.remove(item.id) == 0) message("Загрузка уже недоступна.");
                        index.edit().putStringSet(IDS, own).apply();
                    }
                    show();
                })).show();
        confirm.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();
    }
}
