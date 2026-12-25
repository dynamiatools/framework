package tools.dynamia.app.controllers;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;

/** Lazy child of {@link LeakBook}. */
@Entity
public class LeakChapter {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY)
    private LeakBook book;

    public LeakChapter() {
    }

    public LeakChapter(LeakBook book) {
        this.book = book;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public LeakBook getBook() {
        return book;
    }

    public void setBook(LeakBook book) {
        this.book = book;
    }
}
