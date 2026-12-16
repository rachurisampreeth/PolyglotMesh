package com.polyglotmesh.service;

import com.polyglotmesh.api.Models.SnippetRequest;
import com.polyglotmesh.model.Snippet;
import com.polyglotmesh.repository.SnippetRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.ANY)
@Import(SnippetService.class)
class SnippetCapacityTest {
    @Autowired SnippetService service;
    @Autowired SnippetRepository repository;
    @Autowired EntityManager entityManager;

    @Test void savesAndReloads150IndependentScripts() {
        List<String> languages = List.of("java", "python", "javascript");
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < 150; i++) {
            String language = languages.get(i % languages.size());
            String code = switch (language) {
                case "java" -> "class Main { public static void main(String[] args) { System.out.println(" + i + "); } }";
                case "python" -> "print(" + i + ")";
                default -> "print(" + i + ");";
            };
            Snippet saved = service.create(new SnippetRequest("Capacity test " + i, language, code, null));
            assertTrue(ids.add(saved.id));
        }
        // Force the rows into H2, then discard the persistence-context cache.
        repository.flush();
        entityManager.clear();
        List<Snippet> reloaded = service.list();
        assertEquals(150, reloaded.size());
        assertEquals(ids, reloaded.stream().map(s -> s.id).collect(Collectors.toSet()));
        for (String language : languages) assertEquals(50, reloaded.stream().filter(s -> language.equals(s.language)).count());
        Snippet original = reloaded.get(0);
        service.update(original.id, new SnippetRequest("Edited script", original.language, original.code, original.version));
        repository.flush();
        entityManager.clear();
        assertEquals(150, service.list().size());
        assertEquals(2, repository.findById(original.id).orElseThrow().version);
    }
}
