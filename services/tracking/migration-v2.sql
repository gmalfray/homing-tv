-- À lancer une fois, une fois les tables du nouveau service créées (première demande à /v2) : reprend les séries de l'ancien service dans le nouveau.
INSERT OR IGNORE INTO shows (owner, key, title, tmdb_id, poster, thumb, baseline_pending, known, last_check, last_message, added_at, updated_at)
SELECT owner, key, title, tmdb_id, poster, thumb, baseline_pending, known, last_check, last_message, added_at, updated_at
FROM tracked_shows WHERE owner LIKE 'plex:%';
