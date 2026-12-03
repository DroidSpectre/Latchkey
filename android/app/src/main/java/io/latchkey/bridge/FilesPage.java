package io.latchkey.bridge;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Environment;
import android.util.Base64;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class FilesPage {
    private static final int CHUNK = 256 * 1024;

    private final Activity activity;
    private final List<Location> locations = new ArrayList<Location>();
    private final Map<String, List<String>> histories = new HashMap<String, List<String>>();
    private final Map<String, List<String>> forwards = new HashMap<String, List<String>>();
    private final Map<String, Boolean> accessCache = new HashMap<String, Boolean>();
    private final List<Entry> entries = new ArrayList<Entry>();

    private LinearLayout rail;
    private LinearLayout breadcrumbs;
    private TextView pathText;
    private TextView statusText;
    private TextView clipboardText;
    private ListView list;
    private EntryAdapter adapter;
    private Button homeButton;
    private Button backButton;
    private Button upButton;
    private Button forwardButton;
    private Button refreshButton;
    private Location current;
    private String selected;
    private String selectedType;
    private int lastClickPosition = -1;
    private long lastClickTime = 0L;
    private Clipboard clipboard;
    private boolean busy;
    private AlertDialog progressDialog;
    private ProgressBar progressBar;
    private TextView progressText;

    private FilesPage(Activity activity) {
        this.activity = activity;
    }

    static View build(Activity activity) {
        return new FilesPage(activity).buildView();
    }

    private View buildView() {
        loadLocations();
        for (int i = 0; i < locations.size(); i++) {
            if ("downloads".equals(locations.get(i).type)) {
                current = locations.get(i);
                break;
            }
        }
        if (current == null && !locations.isEmpty()) current = locations.get(0);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(Ui.BG);

        ScrollView railScroll = new ScrollView(activity);
        railScroll.setHorizontalScrollBarEnabled(false);
        railScroll.setVerticalScrollBarEnabled(false);
        railScroll.setBackground(Ui.card(activity, Ui.CARD, Ui.BORDER, 0));
        rail = new LinearLayout(activity);
        rail.setOrientation(LinearLayout.VERTICAL);
        railScroll.addView(rail, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        int railWidth = Ui.dp(activity, 78);
        root.addView(railScroll, new LinearLayout.LayoutParams(railWidth,
                LinearLayout.LayoutParams.MATCH_PARENT));
        renderRail();

        LinearLayout pane = new LinearLayout(activity);
        pane.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(activity, 12);
        pane.setPadding(pad, pad, pad, pad);
        root.addView(pane, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.MATCH_PARENT, 1f));

        TextView title = Ui.text(activity, "File explorer", 18f, Ui.TEXT, Ui.sansBold());
        pane.addView(title);
        TextView hint = Ui.text(activity,
                "Locations + paired devices are on the left",
                10f, Ui.MUTED, Ui.sans());
        hint.setSingleLine(true);
        hint.setEllipsize(android.text.TextUtils.TruncateAt.END);
        hint.setPadding(0, Ui.dp(activity, 1), 0, Ui.dp(activity, 6));
        pane.addView(hint);

        LinearLayout tools = new LinearLayout(activity);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.setGravity(android.view.Gravity.CENTER_VERTICAL);
        homeButton = iconButton("⌂", "Home", new View.OnClickListener() {
            public void onClick(View view) { home(); }
        });
        backButton = iconButton("←", "Back", new View.OnClickListener() {
            public void onClick(View view) { back(); }
        });
        upButton = iconButton("↑", "Parent folder", new View.OnClickListener() {
            public void onClick(View view) { up(); }
        });
        forwardButton = iconButton("→", "Forward", new View.OnClickListener() {
            public void onClick(View view) { forward(); }
        });
        refreshButton = iconButton("⟳", "Refresh", new View.OnClickListener() {
            public void onClick(View view) { refresh(); }
        });
        tools.addView(homeButton);
        tools.addView(backButton);
        tools.addView(upButton);
        tools.addView(forwardButton);
        tools.addView(refreshButton);
        pane.addView(tools);

        HorizontalScrollView crumbScroll = new HorizontalScrollView(activity);
        crumbScroll.setHorizontalScrollBarEnabled(false);
        breadcrumbs = new LinearLayout(activity);
        breadcrumbs.setOrientation(LinearLayout.HORIZONTAL);
        breadcrumbs.setGravity(android.view.Gravity.CENTER_VERTICAL);
        crumbScroll.addView(breadcrumbs);
        pane.addView(crumbScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(activity, 34)));

        pathText = Ui.text(activity, "", 10.5f, Ui.FAINT, Ui.mono());
        pathText.setSingleLine(true);
        pathText.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        pathText.setPadding(0, 0, 0, Ui.dp(activity, 6));
        pane.addView(pathText);

        list = new ListView(activity);
        list.setDividerHeight(0);
        list.setBackgroundColor(Ui.CARD);
        list.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        adapter = new EntryAdapter(entries);
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                Entry entry = entries.get(position);
                long now = System.currentTimeMillis();
                boolean doubleTap = position == lastClickPosition
                        && now - lastClickTime < 500L
                        && entry.path.equals(selected);
                lastClickPosition = position;
                lastClickTime = now;
                if (doubleTap && "dir".equals(entry.type)) {
                    openSelected();
                    return;
                }
                selected = entry.path;
                selectedType = entry.type;
                adapter.notifyDataSetChanged();
                setStatus("Selected: " + entry.name);
            }
        });
        pane.addView(list);

        clipboardText = Ui.text(activity, "Clipboard: empty", 10.5f, Ui.MUTED, Ui.sans());
        clipboardText.setPadding(0, Ui.dp(activity, 6), 0, Ui.dp(activity, 6));
        pane.addView(clipboardText);

        LinearLayout actions = new LinearLayout(activity);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.addView(actionButton("Open", Ui.KIND_SECONDARY, new View.OnClickListener() {
            public void onClick(View view) { openSelected(); }
        }, "Open selected folder"));
        actions.addView(actionButton("Copy", Ui.KIND_PRIMARY, new View.OnClickListener() {
            public void onClick(View view) { copySelected(); }
        }, "Copy selected item"));
        actions.addView(actionButton("Paste", Ui.KIND_PRIMARY, new View.OnClickListener() {
            public void onClick(View view) { pasteClipboard(); }
        }, "Paste clipboard here"));
        pane.addView(actions);

        LinearLayout actions2 = new LinearLayout(activity);
        actions2.setOrientation(LinearLayout.HORIZONTAL);
        actions2.addView(actionButton("New folder", Ui.KIND_SECONDARY,
                new View.OnClickListener() {
                    public void onClick(View view) { newFolder(); }
                }, "New folder"));
        actions2.addView(actionButton("Delete", Ui.KIND_DANGER, new View.OnClickListener() {
            public void onClick(View view) { deleteSelected(); }
        }, "Delete selected item"));
        actions2.addView(actionButton("Details", Ui.KIND_MUTED, new View.OnClickListener() {
            public void onClick(View view) { showDetails(); }
        }, "Show details"));
        pane.addView(actions2);

        statusText = Ui.text(activity, "", 11f, Ui.MUTED, Ui.sans());
        statusText.setPadding(0, Ui.dp(activity, 6), 0, 0);
        pane.addView(statusText);

        refresh();
        return root;
    }

    private Button iconButton(String glyph, String description, View.OnClickListener listener) {
        Button button = Ui.button(activity, glyph, Ui.KIND_SECONDARY, Ui.TEAL, true);
        button.setTextSize(16f);
        button.setSingleLine(true);
        button.setContentDescription(description);
        button.setOnClickListener(listener);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                Ui.dp(activity, 44), Ui.dp(activity, 38));
        params.rightMargin = Ui.dp(activity, 4);
        button.setLayoutParams(params);
        return button;
    }

    private Button actionButton(String label, int kind, View.OnClickListener listener,
                                String description) {
        Button button = Ui.button(activity, label, kind, Ui.TEAL, true);
        button.setSingleLine(true);
        button.setTextSize(11.5f);
        button.setContentDescription(description);
        button.setOnClickListener(listener);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0,
                Ui.dp(activity, 38), 1f);
        params.rightMargin = Ui.dp(activity, 3);
        button.setLayoutParams(params);
        return button;
    }

    private void loadLocations() {
        locations.clear();
        String removable = removableStorage();
        if (removable != null) {
            locations.add(new Location("sdcard", "", "SDCARD", removable,
                    R.drawable.ic_folder));
        }
        locations.add(new Location("main", "", "MainStorage",
                Environment.getExternalStorageDirectory().getAbsolutePath(), R.drawable.ic_home));
        locations.add(new Location("downloads", "", "Downloads",
                downloadPath(), R.drawable.ic_folder));
        locations.add(new Location("images", "", "Images", imagePath(),
                R.drawable.ic_camera));
        locations.add(new Location("trash", "", "Recycle Bin", trashPath(),
                android.R.drawable.ic_menu_delete));
        try {
            JSONObject lan = LanProxy.handle(activity, "lan-list", Json.obj());
            JSONArray rows = lan.optJSONArray("peers");
            for (int i = 0; rows != null && i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                addPeerLocation("lan", row, row.optString("name", "LAN device"),
                        R.drawable.ic_link);
            }
            JSONObject bt = BtProxy.handle(activity, "bt-list", Json.obj());
            rows = bt.optJSONArray("peers");
            for (int i = 0; rows != null && i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                addPeerLocation("bt", row, row.optString("name", "BT device"),
                        R.drawable.ic_bluetooth);
            }
        } catch (Exception failure) {
            setStatus("Paired device list: " + failure.getMessage());
        }
    }

    private void addPeerLocation(final String type, JSONObject row, String name, int icon) {
        Location location = new Location(type, row.optString("id"),
                (type + " · " + name), remoteHome(), icon);
        location.status = row.optString("status", PeerStatus.UNKNOWN);
        locations.add(location);
        final Location target = location;
        PeerStatus.probeAsync(activity, type, location.id, new PeerStatus.Callback() {
            public void onResult(String status) {
                target.status = status;
                if (rail != null) renderRail();
            }
        });
    }

    private String removableStorage() {
        List<String> roots = RemovableStore.roots(activity);
        return roots.isEmpty() ? null : roots.get(0);
    }

    private String downloadPath() {
        File shared = Environment.getExternalStorageDirectory();
        return new File(shared, "Download").getAbsolutePath();
    }

    private String imagePath() {
        File shared = Environment.getExternalStorageDirectory();
        return new File(shared, "DCIM").getAbsolutePath();
    }

    private String trashPath() {
        File shared = Environment.getExternalStorageDirectory();
        String[] candidates = {
                new File(new File(shared, "Android"), ".Trash").getAbsolutePath(),
                new File(shared, ".Trash").getAbsolutePath(),
                "/sdcard/Android/.Trash",
                new File(new File(shared, "Download"), ".Trash").getAbsolutePath()
        };
        for (int i = 0; i < candidates.length; i++) {
            File candidate = new File(candidates[i]);
            if (candidate.isDirectory()) return candidate.getAbsolutePath();
        }
        return candidates[0];
    }

    private String remoteHome() {
        File shared = Environment.getExternalStorageDirectory();
        return shared == null ? "/" : shared.getAbsolutePath();
    }

    private void renderRail() {
        rail.removeAllViews();
        for (int i = 0; i < locations.size(); i++) {
            final Location location = locations.get(i);
            LinearLayout item = new LinearLayout(activity);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(android.view.Gravity.CENTER);
            int pad = Ui.dp(activity, 8);
            item.setPadding(pad, pad, pad, pad);
            if (current != null && location.key().equals(current.key())) {
                item.setBackground(Ui.card(activity, Ui.CARD_DEEP, Ui.TEAL, 10));
            }
            ImageView icon = Ui.icon(activity, location.icon, Ui.TEAL, 20);
            TextView label = Ui.text(activity, location.label, 10f, Ui.TEXT, Ui.sansMedium());
            label.setMaxLines(2);
            label.setGravity(android.view.Gravity.CENTER);
            item.addView(icon);
            item.addView(label);
            if (isRemote(location)) {
                TextView state = Ui.text(activity, PeerStatus.label(location.status), 9f,
                        PeerStatus.color(location.status), Ui.sansMedium());
                state.setGravity(android.view.Gravity.CENTER);
                item.addView(state);
            }
            item.setOnClickListener(new View.OnClickListener() {
                public void onClick(View view) {
                    if (isRemote(location)) {
                        openPeer(location);
                        return;
                    }
                    current = location;
                    selected = null;
                    selectedType = null;
                    renderRail();
                    refresh();
                }
            });
            rail.addView(item);
        }
    }

    private String path() {
        return current == null ? "/" : current.path;
    }

    private List<String> history() {
        String key = current == null ? "none" : current.key();
        List<String> stack = histories.get(key);
        if (stack == null) {
            stack = new ArrayList<String>();
            histories.put(key, stack);
        }
        return stack;
    }

    private List<String> forwards() {
        String key = current == null ? "none" : current.key();
        List<String> stack = forwards.get(key);
        if (stack == null) {
            stack = new ArrayList<String>();
            forwards.put(key, stack);
        }
        return stack;
    }

    private void navigate(String path, boolean remember) {
        if (remember && current != null && !path.equals(current.path)) {
            history().add(current.path);
            forwards().clear();
        }
        current.path = path;
        selected = null;
        selectedType = null;
    }

    private void back() {
        List<String> stack = history();
        if (stack.isEmpty()) return;
        forwards().add(current.path);
        current.path = stack.remove(stack.size() - 1);
        selected = null;
        refresh();
    }

    private void forward() {
        List<String> stack = forwards();
        if (stack.isEmpty()) return;
        history().add(current.path);
        current.path = stack.remove(stack.size() - 1);
        selected = null;
        refresh();
    }

    private void up() {
        File parent = new File(path()).getParentFile();
        if (parent != null) {
            navigate(parent.getAbsolutePath(), true);
            refresh();
        }
    }

    private void home() {
        if (current == null) return;
        navigate(current.defaultPath, true);
        refresh();
    }

    private void openSelected() {
        if (selected == null) {
            Toast.makeText(activity, "Select an item first", Toast.LENGTH_SHORT).show();
            return;
        }
        if ("dir".equals(selectedType)) {
            if (!canOpen(current, selected)) {
                Toast.makeText(activity, "This folder cannot be opened", Toast.LENGTH_SHORT).show();
                return;
            }
            navigate(selected, true);
            refresh();
        } else {
            showDetails();
        }
    }

    private void refreshNavButtons() {
        history();
        forwards();
        backButton.setEnabled(!history().isEmpty());
        forwardButton.setEnabled(!forwards().isEmpty());
        backButton.setAlpha(backButton.isEnabled() ? 1f : 0.4f);
        forwardButton.setAlpha(forwardButton.isEnabled() ? 1f : 0.4f);
        File parent = new File(path()).getParentFile();
        upButton.setEnabled(parent != null && canOpen(current, parent.getAbsolutePath()));
        homeButton.setEnabled(current != null && canOpen(current, current.defaultPath));
        upButton.setAlpha(upButton.isEnabled() ? 1f : 0.4f);
        homeButton.setAlpha(homeButton.isEnabled() ? 1f : 0.4f);
    }

    private void refresh() {
        if (current == null) {
            entries.clear();
            adapter.notifyDataSetChanged();
            return;
        }
        selected = null;
        selectedType = null;
        lastClickPosition = -1;
        entries.clear();
        accessCache.clear();
        if (isRemote(current)) {
            refreshRemote(current, current.path);
            pathText.setText(current.label + "  ·  " + current.path);
            renderBreadcrumbs();
            renderRail();
            refreshNavButtons();
            updateClipboardText();
            return;
        }
        entries.addAll(listEntries(current, current.path));
        finishRefresh(current, current.path);
    }

    private void openPeer(final Location location) {
        setStatus("Checking " + location.label + "…");
        PeerStatus.probeAsync(activity, location.type, location.id,
                new PeerStatus.Callback() {
                    public void onResult(String status) {
                        location.status = status;
                        renderRail();
                        if (PeerStatus.ONLINE.equals(status)) {
                            current = location;
                            selected = null;
                            selectedType = null;
                            refresh();
                        } else if (PeerStatus.UNKNOWN.equals(status)) {
                            setStatus("Peer status unknown: " + location.label);
                            Toast.makeText(activity, "Peer status unknown: " + location.label,
                                    Toast.LENGTH_SHORT).show();
                        } else {
                            setStatus("Peer offline: " + location.label);
                            Toast.makeText(activity, "Peer offline: " + location.label,
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                });
    }

    private void refreshRemote(final Location target, final String path) {
        entries.add(new Entry("Connecting to " + target.label + "…", "", "other", 0, 0));
        adapter.notifyDataSetChanged();
        new Thread(new Runnable() {
            public void run() {
                final List<Entry> rows = listEntries(target, path);
                activity.runOnUiThread(new Runnable() {
                    public void run() {
                        if (current != target) return;
                        entries.clear();
                        entries.addAll(rows);
                        finishRefresh(target, path);
                    }
                });
            }
        }, "latchkey-remote-list").start();
    }

    private void finishRefresh(Location target, String path) {
        adapter.notifyDataSetChanged();
        pathText.setText(target.label + "  ·  " + path);
        renderBreadcrumbs();
        renderRail();
        refreshNavButtons();
        updateClipboardText();
    }

    private List<Entry> listEntries(Location location, String directoryPath) {
        List<Entry> out = new ArrayList<Entry>();
        if (location == null) return out;
        if (isRemote(location)) {
            try {
                JSONObject response = remote(location, "list", directoryPath, 0, 500, null);
                JSONArray rows = response.optJSONArray("entries");
                for (int i = 0; rows != null && i < rows.length(); i++) {
                    JSONObject row = rows.getJSONObject(i);
                    out.add(new Entry(row.optString("name"), row.optString("path"),
                            row.optString("type", "file"), row.optLong("size"),
                            row.optLong("mtime")));
                }
            } catch (Exception failure) {
                out.add(new Entry("Error: " + failure.getMessage(), "", "other", 0, 0));
            }
            return out;
        }
        File directory = new File(directoryPath);
        File[] children = directory.listFiles();
        if (children == null) {
            out.add(new Entry("Cannot list this folder; check All-files access",
                    "", "other", 0, 0));
            return out;
        }
        Arrays.sort(children, new Comparator<File>() {
            public int compare(File a, File b) {
                if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        for (int i = 0; i < children.length; i++) {
            File child = children[i];
            String type = child.isDirectory() ? "dir" : (child.isFile() ? "file" : "other");
            out.add(new Entry(child.getName(), child.getAbsolutePath(),
                    type, child.length(), child.lastModified()));
        }
        return out;
    }

    private boolean canOpen(Location location, String directoryPath) {
        if (location == null || directoryPath == null) return false;
        String cacheKey = location.key() + ":" + directoryPath;
        Boolean cached = accessCache.get(cacheKey);
        if (cached != null) return cached.booleanValue();
        boolean openable;
        if (isRemote(location)) {
            try {
                JSONObject response = remote(location, "list", directoryPath, 0, 1, null);
                openable = response.optJSONArray("entries") != null;
            } catch (Exception failure) {
                openable = false;
            }
        } else {
            File directory = new File(directoryPath);
            openable = directory.isDirectory() && directory.canRead()
                    && directory.listFiles() != null;
        }
        accessCache.put(cacheKey, Boolean.valueOf(openable));
        return openable;
    }

    private boolean isRemote(Location location) {
        return location != null && ("lan".equals(location.type) || "bt".equals(location.type));
    }

    private void renderBreadcrumbs() {
        breadcrumbs.removeAllViews();
        String[] parts = path().split("/");
        StringBuilder built = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (part.length() == 0) {
                if (i == 0) breadcrumbs.addView(crumb("/", "/"));
                continue;
            }
            built.append("/").append(part);
            final String target = built.toString();
            if (i > 1) breadcrumbs.addView(Ui.text(activity, "›", 11f, Ui.FAINT, Ui.sans()));
            breadcrumbs.addView(crumb(part, target));
        }
    }

    private Button crumb(String label, final String target) {
        final Location location = current;
        boolean openable = canOpen(location, target);
        Button button = Ui.button(activity, label,
                openable ? Ui.KIND_SECONDARY : Ui.KIND_DANGER,
                openable ? Ui.TEAL : Ui.RED, true);
        button.setTextSize(11.5f);
        button.setSingleLine(true);
        button.setEnabled(openable);
        button.setAlpha(1f);
        if (openable) {
            button.setOnClickListener(new View.OnClickListener() {
                public void onClick(View view) {
                    navigate(target, true);
                    refresh();
                }
            });
        }
        return button;
    }

    private JSONObject remote(Location peer, String op, String path, int offset,
                              int limit, String data) throws Exception {
        return remote(peer, op, path, offset, limit, data, false);
    }

    private JSONObject remote(Location peer, String op, String path, int offset,
                              int limit, String data, boolean recursive) throws Exception {
        JSONObject inner = Json.obj();
        Json.put(inner, "v", 1);
        Json.put(inner, "id", UUID.randomUUID().toString());
        Json.put(inner, "ts", System.currentTimeMillis());
        Json.put(inner, "op", op);
        Json.put(inner, "path", path);
        if (limit > 0) Json.put(inner, "limit", limit);
        Json.put(inner, "offset", offset);
        if (recursive) Json.put(inner, "recursive", true);
        if (data != null) Json.put(inner, "data", data);
        JSONObject request = Json.obj();
        Json.put(request, "peer", peer.id);
        Json.put(request, "req", inner);
        JSONObject response = "lan".equals(peer.type)
                ? LanProxy.handle(activity, "lan-rpc", request)
                : BtProxy.handle(activity, "bt-rpc", request);
        if (!response.optBoolean("ok", false)) {
            throw new Exception(response.optString("error", "remote operation failed"));
        }
        return response;
    }

    private void copySelected() {
        if (selected == null || (!"file".equals(selectedType) && !"dir".equals(selectedType))) {
            Toast.makeText(activity, "Select a file or folder first", Toast.LENGTH_SHORT).show();
            return;
        }
        clipboard = new Clipboard(current, selected,
                new File(selected).getName(), selectedType);
        updateClipboardText();
        setStatus("Copied " + clipboard.name + " to clipboard");
    }

    private void pasteClipboard() {
        if (clipboard == null) {
            Toast.makeText(activity, "Clipboard is empty", Toast.LENGTH_SHORT).show();
            return;
        }
        if (current == null) return;
        final Location source = clipboard.location;
        final String from = clipboard.path;
        final Location target = current;
        final String toPath = join(target.path, clipboard.name);
        final String type = clipboard.type;
        if (!exists(target, toPath)) {
            startPaste(source, from, target, toPath, type, clipboard.name);
            return;
        }
        String message = "dir".equals(type)
                ? "A folder named " + clipboard.name + " already exists here.\n\n"
                        + "Rename creates a new folder. Replace merges and overwrites matching files."
                : "A file named " + clipboard.name + " already exists here.\n\n"
                        + "Rename creates a copy under a new name. Replace overwrites it.";
        new AlertDialog.Builder(activity).setTitle("Name already exists")
                .setMessage(message)
                .setCancelable(false)
                .setItems(new CharSequence[] { "Rename", "Replace", "Skip", "Cancel" },
                        new android.content.DialogInterface.OnClickListener() {
                            public void onClick(android.content.DialogInterface dialog, int which) {
                                if (which == 0) {
                                    String name = uniqueName(target, target.path, clipboard.name);
                                    startPaste(source, from, target,
                                            join(target.path, name), type, name);
                                } else if (which == 1) {
                                    startPaste(source, from, target, toPath, type, clipboard.name);
                                } else if (which == 2) {
                                    setStatus("Skipped " + clipboard.name);
                                } else {
                                    setStatus("Paste cancelled");
                                }
                            }
                        })
                .show();
    }

    private String uniqueName(Location location, String directory, String original) {
        int dot = original.lastIndexOf('.');
        String base = dot > 0 ? original.substring(0, dot) : original;
        String extension = dot > 0 ? original.substring(dot) : "";
        for (int i = 2; i < 1000; i++) {
            String candidate = base + " (" + i + ")" + extension;
            if (!exists(location, join(directory, candidate))) return candidate;
        }
        return base + " (" + System.currentTimeMillis() + ")" + extension;
    }

    private void startPaste(final Location source, final String from,
                            final Location target, final String toPath, final String type,
                            final String displayName) {
        runTransfer("Copying " + displayName, new Runnable() {
            public void run() {
                try {
                    if ("dir".equals(type)) {
                        copyTree(source, from, target, toPath);
                    } else {
                        transfer(source, from, target, toPath);
                    }
                    finish("Copied " + displayName + " to " + target.label);
                    refresh();
                } catch (final Exception failure) {
                    fail(failure);
                }
            }
        });
    }

    private boolean exists(Location location, String path) {
        if (isRemote(location)) {
            try {
                remote(location, "stat", path, 0, 0, null);
                return true;
            } catch (Exception failure) {
                return false;
            }
        }
        return new File(path).exists();
    }

    private void copyTree(Location source, String fromDir, Location target, String toDir)
            throws Exception {
        ensureDirectory(target, toDir);
        List<Entry> children = listEntries(source, fromDir);
        for (int i = 0; i < children.size(); i++) {
            Entry child = children.get(i);
            if (child.path.length() == 0 || "other".equals(child.type)) continue;
            String destination = join(toDir, child.name);
            if ("dir".equals(child.type)) {
                copyTree(source, child.path, target, destination);
            } else {
                transfer(source, child.path, target, destination);
            }
        }
    }

    private void ensureDirectory(Location location, String path) throws Exception {
        if (isRemote(location)) {
            remote(location, "mkdir", path, 0, 0, null);
        } else {
            File directory = new File(path);
            if (!directory.isDirectory() && !directory.mkdirs()) {
                throw new Exception("could not create " + path);
            }
        }
    }

    private void transfer(Location source, String from, Location target, String to)
            throws Exception {
        byte[] buffer = new byte[CHUNK];
        long offset = 0L;
        long total = sizeOf(source, from);
        boolean first = true;
        while (true) {
            byte[] data = readChunk(source, from, offset, buffer.length);
            if (data == null || data.length == 0) break;
            writeChunk(target, to, data, offset, first);
            offset += data.length;
            first = false;
            progress(offset, total);
            if (data.length < buffer.length) break;
        }
        if (first) writeChunk(target, to, new byte[0], 0, true);
    }

    private long sizeOf(Location location, String path) throws Exception {
        if (isRemote(location)) {
            return remote(location, "stat", path, 0, 0, null).optLong("size");
        }
        return new File(path).length();
    }

    private byte[] readChunk(Location location, String path, long offset, int length)
            throws Exception {
        if (isRemote(location)) {
            JSONObject response = remote(location, "read", path, (int) offset, length, null);
            return Base64.decode(response.optString("data", ""), Base64.DEFAULT);
        }
        RandomAccessFile in = new RandomAccessFile(path, "r");
        try {
            in.seek(offset);
            byte[] data = new byte[length];
            int count = in.read(data);
            return count <= 0 ? new byte[0] : Arrays.copyOf(data, count);
        } finally {
            in.close();
        }
    }

    private void writeChunk(Location location, String path, byte[] data, long offset,
                            boolean truncate) throws Exception {
        if (isRemote(location)) {
            remote(location, "write", path, (int) offset, 0,
                    Base64.encodeToString(data, Base64.DEFAULT));
            return;
        }
        RandomAccessFile out = new RandomAccessFile(path, "rw");
        try {
            if (truncate) out.setLength(0L);
            out.seek(truncate ? 0L : out.length());
            out.write(data);
        } finally {
            out.close();
        }
    }

    private void deleteLocal(File file) throws Exception {
        boolean symbolic = java.nio.file.Files.isSymbolicLink(file.toPath());
        if (!symbolic && file.isDirectory() && !file.isFile()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (int i = 0; i < children.length; i++) deleteLocal(children[i]);
            }
        }
        if (!file.delete()) throw new Exception("could not delete " + file.getAbsolutePath());
    }

    private void newFolder() {
        if (current == null) return;
        final android.widget.EditText input = new android.widget.EditText(activity);
        input.setHint("Folder name");
        new AlertDialog.Builder(activity).setTitle("New folder").setView(input)
                .setPositiveButton("Create", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        String name = input.getText().toString().trim();
                        if (name.length() == 0) return;
                        String path = join(path(), name);
                        try {
                            if (isRemote(current)) {
                                remote(current, "mkdir", path, 0, 0, null);
                            } else if (!new File(path).mkdirs()) {
                                throw new Exception("could not create " + path);
                            }
                            refresh();
                            setStatus("Created " + name);
                        } catch (Exception failure) {
                            setStatus("Create failed: " + failure.getMessage());
                        }
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void deleteSelected() {
        if (selected == null) {
            Toast.makeText(activity, "Select an item first", Toast.LENGTH_SHORT).show();
            return;
        }
        final String target = selected;
        final boolean directory = "dir".equals(selectedType);
        String message = directory
                ? target + "\n\nThis folder and everything inside it will be permanently deleted."
                : target + "\n\nThis file will be permanently deleted.";
        new AlertDialog.Builder(activity)
                .setTitle(directory ? "Delete folder?" : "Delete file?")
                .setMessage(message)
                .setCancelable(false)
                .setPositiveButton("Delete", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        try {
                            if (isRemote(current)) {
                                remote(current, "delete", target, 0, 0, null, true);
                            } else {
                                deleteLocal(new File(target));
                            }
                            refresh();
                            setStatus("Deleted " + target);
                        } catch (Exception failure) {
                            setStatus("Delete failed: " + failure.getMessage());
                        }
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void showDetails() {
        String text = "Location: " + (current == null ? "none" : current.label)
                + "\nPath: " + (current == null ? "-" : current.path)
                + "\nSelected: " + (selected == null ? "none" : selected)
                + "\nType: " + (selectedType == null ? "none" : selectedType)
                + "\nClipboard: " + (clipboard == null ? "empty" : clipboard.path);
        new AlertDialog.Builder(activity).setTitle("Details").setMessage(text)
                .setPositiveButton("Close", null).show();
    }

    private void runTransfer(String title, Runnable work) {
        if (busy) {
            Toast.makeText(activity, "A transfer is already running", Toast.LENGTH_SHORT).show();
            return;
        }
        busy = true;
        showProgress(title);
        new Thread(work, "latchkey-ui-transfer").start();
    }

    private void showProgress(String title) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(activity, 18);
        box.setPadding(pad, pad, pad, pad);
        progressText = Ui.text(activity, "Starting...", 12f, Ui.MUTED, Ui.mono());
        progressBar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        box.addView(progressText);
        box.addView(progressBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(activity, 8)));
        progressDialog = new AlertDialog.Builder(activity).setTitle(title)
                .setView(box).setCancelable(false).create();
        progressDialog.show();
    }

    private void progress(final long done, final long total) {
        activity.runOnUiThread(new Runnable() {
            public void run() {
                if (progressText != null) progressText.setText(done + " / " + total + " bytes");
                if (progressBar != null) {
                    int percent = total > 0 ? (int) (done * 100 / total) : 0;
                    progressBar.setProgress(Math.max(0, Math.min(100, percent)));
                }
            }
        });
    }

    private void finish(final String message) {
        activity.runOnUiThread(new Runnable() {
            public void run() {
                dismissProgress();
                setStatus(message);
            }
        });
    }

    private void fail(final Exception failure) {
        activity.runOnUiThread(new Runnable() {
            public void run() {
                dismissProgress();
                setStatus("Transfer failed: " + failure.getMessage());
            }
        });
    }

    private void dismissProgress() {
        if (progressDialog != null && progressDialog.isShowing()) progressDialog.dismiss();
        progressDialog = null;
        busy = false;
    }

    private void setStatus(String text) {
        statusText.setText(text);
    }

    private void updateClipboardText() {
        clipboardText.setText(clipboard == null
                ? "Clipboard: empty"
                : "Clipboard: " + clipboard.name + "  (" + clipboard.location.label + ")");
    }

    private static String join(String dir, String name) {
        if (dir.endsWith("/")) return dir + name;
        return dir + "/" + name;
    }

    private static String formatSize(long size) {
        if (size < 1024L) return size + " B";
        if (size < 1024L * 1024L) return (size / 1024L) + " KiB";
        return (size / (1024L * 1024L)) + " MiB";
    }

    private final class EntryAdapter extends BaseAdapter {
        private final List<Entry> rows;

        EntryAdapter(List<Entry> rows) {
            this.rows = rows;
        }

        public int getCount() { return rows.size(); }
        public Object getItem(int position) { return rows.get(position); }
        public long getItemId(int position) { return position; }

        public View getView(int position, View convertView, ViewGroup parent) {
            Entry entry = rows.get(position);
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            int pad = Ui.dp(activity, 9);
            row.setPadding(pad, pad, pad, pad);
            if (entry.path.equals(selected)) {
                row.setBackground(Ui.card(activity, Ui.CARD_DEEP, Ui.TEAL, 10));
            }
            int iconRes = "dir".equals(entry.type)
                    ? R.drawable.ic_folder
                    : android.R.drawable.ic_menu_save;
            ImageView icon = Ui.icon(activity, iconRes,
                    "dir".equals(entry.type) ? Ui.TEAL : Ui.MUTED, 20);
            row.addView(icon);
            LinearLayout text = new LinearLayout(activity);
            text.setOrientation(LinearLayout.VERTICAL);
            text.setLayoutParams(new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            text.setPadding(Ui.dp(activity, 10), 0, 0, 0);
            text.addView(Ui.text(activity, entry.name, 12.5f, Ui.TEXT, Ui.sansMedium()));
            String meta = "dir".equals(entry.type) ? "folder" : formatSize(entry.size);
            text.addView(Ui.text(activity, meta, 10f, Ui.FAINT, Ui.mono()));
            row.addView(text);
            return row;
        }
    }

    private static final class Entry {
        final String name;
        final String path;
        final String type;
        final long size;
        final long mtime;

        Entry(String name, String path, String type, long size, long mtime) {
            this.name = name;
            this.path = path;
            this.type = type;
            this.size = size;
            this.mtime = mtime;
        }
    }

    private static final class Location {
        final String type;
        final String id;
        final String label;
        final String defaultPath;
        final int icon;
        String path;
        String status;

        Location(String type, String id, String label, String path, int icon) {
            this.type = type;
            this.id = id;
            this.label = label;
            this.defaultPath = path;
            this.path = path;
            this.icon = icon;
        }

        String key() {
            return type + ":" + id;
        }
    }

    private static final class Clipboard {
        final Location location;
        final String path;
        final String name;
        final String type;

        Clipboard(Location location, String path, String name, String type) {
            this.location = location;
            this.path = path;
            this.name = name;
            this.type = type;
        }
    }
}
