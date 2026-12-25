package com.example.intelligent_cv_matching_ai_agent.config.shared;

import com.example.intelligent_cv_matching_ai_agent.repository.shared.SqlStore;
import com.example.intelligent_cv_matching_ai_agent.util.shared.resume.ResumeSocialIcons;
import jakarta.annotation.PostConstruct;
import java.util.LinkedHashMap;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.stereotype.Component;
import static com.example.intelligent_cv_matching_ai_agent.util.shared.Values.text;

@Component
@DependsOnDatabaseInitialization
public class ResumeSocialIconCatalog {

    private final SqlStore db;

    public ResumeSocialIconCatalog(
        SqlStore db) {
        this.db = db;
    }

    @PostConstruct
    void load() {
        var icons = new LinkedHashMap<String, ResumeSocialIcons.Icon>();
        if (Boolean.TRUE
            .equals(db.one("SELECT to_regclass('resume_social_icons') IS NOT NULL AS present").get("present"))) {
            for (var row : db.list("SELECT provider, display_name, svg_path FROM resume_social_icons")) {
                icons.put(
                    text(row.get("provider")),
                    new ResumeSocialIcons.Icon(text(row.get("display_name")), text(row.get("svg_path")))
                );
            }
        }
        ResumeSocialIcons.configure(icons);
    }
}
