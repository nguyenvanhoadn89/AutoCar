package com.nhaceq.app;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import java.util.ArrayList;
import java.util.List;

final class TrackAdapter extends RecyclerView.Adapter<TrackAdapter.Holder> {
    interface Listener {
        void onClick(int position);

        void onMenu(View anchor, int position);
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final ImageView image;
        final TextView title;
        final TextView subtitle;
        /** Null với bố cục không có menu. */
        final View menu;

        Holder(View view) {
            super(view);
            image = view.findViewById(R.id.image);
            image.setBackgroundResource(R.drawable.yt_rounded);
            image.setClipToOutline(true);
            title = view.findViewById(R.id.title);
            subtitle = view.findViewById(R.id.subtitle);
            menu = view.findViewById(R.id.menu);
        }
    }

    private final int layout;
    private final Listener listener;
    private List<Track> tracks = new ArrayList<>();
    private String playingId = "";
    private boolean menuVisible = true;

    TrackAdapter(int layout, Listener listener) {
        this.layout = layout;
        this.listener = listener;
    }

    List<Track> tracks() {
        return tracks;
    }

    void set(List<Track> value) {
        tracks = new ArrayList<>(value);
        notifyDataSetChanged();
    }

    /** Danh sách playlist không có menu cho từng mục. */
    void setMenuVisible(boolean visible) {
        menuVisible = visible;
    }

    void append(List<Track> value) {
        int start = tracks.size();
        tracks.addAll(value);
        notifyItemRangeInserted(start, value.size());
    }

    void setPlaying(String id) {
        if (!id.equals(playingId)) {
            playingId = id;
            notifyDataSetChanged();
        }
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        Holder holder = new Holder(LayoutInflater.from(parent.getContext())
                .inflate(layout, parent, false));
        holder.itemView.setOnClickListener(v -> {
            int position = holder.getBindingAdapterPosition();
            if (position != RecyclerView.NO_POSITION) {
                listener.onClick(position);
            }
        });
        if (holder.menu != null) {
            View.OnClickListener openMenu = v -> {
                int position = holder.getBindingAdapterPosition();
                if (position != RecyclerView.NO_POSITION) {
                    listener.onMenu(holder.menu, position);
                }
            };
            holder.menu.setOnClickListener(openMenu);
            // Nút menu nhỏ khó bấm khi đang lái: nhấn giữ cả bài cũng mở được
            holder.itemView.setOnLongClickListener(v -> {
                openMenu.onClick(v);
                return true;
            });
        }
        return holder;
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        Track track = tracks.get(position);
        holder.title.setText(track.title);
        String time = track.durationSeconds > 0 ? Track.formatTime(track.durationSeconds) : "";
        holder.subtitle.setText(track.artist.isEmpty() || time.isEmpty()
                ? track.artist + time : track.artist + "  ·  " + time);
        if (holder.menu != null) {
            holder.menu.setVisibility(menuVisible ? View.VISIBLE : View.GONE);
        }
        holder.itemView.setActivated(track.id.equals(playingId));
        Glide.with(holder.image).load(track.thumbnail).centerCrop()
                .placeholder(R.drawable.yt_artwork_placeholder)
                .error(R.drawable.yt_artwork_placeholder).into(holder.image);
    }

    @Override
    public int getItemCount() {
        return tracks.size();
    }
}