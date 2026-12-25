package tools.dynamia.app.controllers;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;

import java.util.ArrayList;
import java.util.List;

/** Real JPA entity of the headless write tests. */
@Entity
public class LeakBook {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String title;
    @OneToMany(mappedBy = "book", cascade = CascadeType.ALL)
    private List<LeakChapter> chapters = new ArrayList<>();

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public List<LeakChapter> getChapters() {
        return chapters;
    }

    public void setChapters(List<LeakChapter> chapters) {
        this.chapters = chapters;
    }
}
