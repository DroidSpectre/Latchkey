package io.latchkey.bridge;

import android.app.Activity;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

final class TileAdapter extends BaseAdapter {
    private final Activity activity;
    private final List<FilesPage.Entry> rows;
    private final ThumbnailCache thumbnails;
    private String selected;
    private List<String> selectedIds = new ArrayList<String>();

    TileAdapter(Activity activity, List<FilesPage.Entry> rows, ThumbnailCache thumbnails) {
        this.activity = activity;
        this.rows = rows;
        this.thumbnails = thumbnails;
    }

    void setSelected(String value) {
        selected = value;
        notifyDataSetChanged();
    }

    void setSelectedIds(List<String> values) {
        selectedIds = values == null ? new ArrayList<String>() : values;
        notifyDataSetChanged();
    }

    public int getCount() {
        return rows.size();
    }

    public Object getItem(int position) {
        return rows.get(position);
    }

    public long getItemId(int position) {
        return position;
    }

    public View getView(int position, View convertView, ViewGroup parent) {
        FilesPage.Entry entry = rows.get(position);
        LinearLayout tile = new LinearLayout(activity);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        int pad = Ui.dp(activity, 6);
        tile.setPadding(pad, pad, pad, pad);
        if (entry.path.equals(selected) || selectedIds.contains(entry.path)) {
            tile.setBackground(Ui.card(activity, Ui.CARD_DEEP, Ui.TEAL, 10));
        }
        ImageView image = new ImageView(activity);
        image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        image.setLayoutParams(new LinearLayout.LayoutParams(
                Ui.dp(activity, 64), Ui.dp(activity, 64)));
        boolean local = !entry.remote && entry.path.length() > 0
                && ("dir".equals(entry.type) || "file".equals(entry.type));
        if (local) {
            thumbnails.get(new File(entry.path), 64, image);
        } else {
            image.setImageResource("dir".equals(entry.type)
                    ? R.drawable.ic_folder
                    : android.R.drawable.ic_menu_save);
        }
        tile.addView(image);
        TextView name = Ui.text(activity, entry.name, 10.5f, Ui.TEXT, Ui.sansMedium());
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        tile.addView(name);
        String detail = entry.meta == null ? null : entry.meta;
        if (detail == null) {
            detail = "dir".equals(entry.type) ? "folder" : FilesPage.formatSize(entry.size);
        }
        TextView meta = Ui.text(activity, detail, 9f, Ui.FAINT, Ui.mono());
        meta.setSingleLine(true);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        meta.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        tile.addView(meta);
        tile.setFilterTouchesWhenObscured(true);
        return tile;
    }
}
