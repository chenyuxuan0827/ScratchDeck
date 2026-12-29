package com.nous.scratchdeck;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import java.util.List;

/**
 * Library rows: tap a row to load it into the selected deck, or use the round "A"/"B" chips
 * to send it straight to a specific deck. Decks holding this track are highlighted.
 */
public final class TrackAdapter extends ArrayAdapter<Track> {
    public interface DeckPickListener {
        void onPickDeck(Track t, int deck);
    }

    private final LayoutInflater inflater;
    private final int accent;
    private final int normalMuted;
    private final int ink;
    private final DeckPickListener pickListener;
    private final int onDrawableId = R.drawable.bg_play;
    private final int offDrawableId = R.drawable.bg_circle_ghost;
    private Track deckA, deckB;

    public TrackAdapter(Context ctx, List<Track> items, DeckPickListener l) {
        super(ctx, 0, items);
        inflater = LayoutInflater.from(ctx);
        accent = ctx.getColor(R.color.accent);
        normalMuted = ctx.getColor(R.color.muted);
        ink = 0xFF12060B;
        pickListener = l;
    }

    public void setDeckTracks(Track a, Track b) {
        deckA = a;
        deckB = b;
        notifyDataSetChanged();
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        View v = convertView;
        if (v == null) {
            v = inflater.inflate(R.layout.item_track, parent, false);
        }
        TextView title = (TextView) v.findViewById(R.id.itemTitle);
        TextView sub = (TextView) v.findViewById(R.id.itemSub);
        TextView pickA = (TextView) v.findViewById(R.id.itemPickA);
        TextView pickB = (TextView) v.findViewById(R.id.itemPickB);
        Track t = getItem(position);
        if (t == null) return v;

        boolean onA = deckA != null && deckA.equals(t);
        boolean onB = deckB != null && deckB.equals(t);
        boolean loaded = onA || onB;

        title.setText(t.title);
        title.setTextColor(loaded ? accent : getContext().getColor(R.color.text));
        String where = onA && onB ? "A+B 唱盘" : (onA ? "A 唱盘" : (onB ? "B 唱盘" : null));
        sub.setText(where != null ? where + " · " + t.subtitle() : t.subtitle());
        sub.setTextColor(loaded ? accent : normalMuted);

        bindChip(pickA, onA, t, 0, R.string.deck_pick_a);

        bindChip(pickB, onB, t, 1, R.string.deck_pick_b);
        return v;
    }

    private void bindChip(TextView chip, boolean on, Track t, int deck, int desc) {
        chip.setBackgroundResource(on ? onDrawableId : offDrawableId);
        chip.setTextColor(on ? ink : accent);
        chip.setContentDescription(getContext().getString(desc));
        chip.setTag(t);
        chip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (pickListener != null) pickListener.onPickDeck(t, deck);
            }
        });
    }
}
