package com.tripsync.model;

import java.io.Serializable;

public record WishlistItem(long id,
                           long tripId,
                           String placeName,
                           Category category,
                           String note,
                           String authorName) implements Serializable {

    private static final long serialVersionUID = 1L;

    public static final long UNSAVED = -1L;

    public boolean hasAuthor() {
        return authorName != null && !authorName.isBlank();
    }

    public boolean hasNote() {
        return note != null && !note.isBlank();
    }
}
