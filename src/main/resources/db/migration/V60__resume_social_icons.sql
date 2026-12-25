CREATE TABLE resume_social_icons (
    provider varchar(20) PRIMARY KEY CHECK (provider IN ('github', 'linkedin')),
    display_name varchar(40) NOT NULL CHECK (btrim(display_name) <> ''),
    svg_path varchar(1000) NOT NULL CHECK (svg_path ~ '^[Mm][AaCcHhLlMmQqSsTtVvZz0-9 .,+-]+$')
);

INSERT INTO resume_social_icons (provider, display_name, svg_path) VALUES
    ('github', 'GitHub', 'M15 22v-4a4.8 4.8 0 0 0-1-3.5c3 0 6-2 6-5.5.1-1.3-.3-2.5-1-3.5.3-1.2.3-2.4 0-3.5 0 0-1 0-3 1.5-2.6-.5-5.4-.5-8 0C6 2 5 2 5 2c-.3 1.1-.3 2.3 0 3.5A5.4 5.4 0 0 0 4 9c0 3.5 3 5.5 6 5.5-.4.5-.7 1-.8 1.7-.2.6-.3 1.2-.2 1.8v4M9 18c-4.5 2-5-2-7-2'),
    ('linkedin', 'LinkedIn', 'M16 8a6 6 0 0 1 6 6v7h-4v-7a2 2 0 0 0-4 0v7h-4v-7a6 6 0 0 1 6-6zM2 9h4v12H2zM4 6a2 2 0 1 0 0-4 2 2 0 0 0 0 4z');
