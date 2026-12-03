use core_domain::{DomainError, DomainResult};
use rusqlite::params;
use serde::{Deserialize, Serialize};

use crate::{now_epoch_ms, Database};

const RECENT_SEARCHES_LIMIT: i64 = 20;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct StoredSavedAlbum {
    pub album_id: String,
    pub title: String,
    pub artist_name: String,
    pub cover_url: Option<String>,
    pub release_date: Option<String>,
    pub nb_tracks: u32,
    pub record_type: Option<String>,
    pub saved_at: u64,
}

fn storage_err(context: &str, e: rusqlite::Error) -> DomainError {
    DomainError::Storage(format!("{context}: {e}"))
}

const UPSERT_SQL: &str = "INSERT INTO saved_albums
    (album_id, title, artist_name, cover_url, release_date, nb_tracks, record_type, saved_at)
    VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8)
    ON CONFLICT(album_id) DO UPDATE SET
        title = excluded.title,
        artist_name = excluded.artist_name,
        cover_url = excluded.cover_url,
        release_date = excluded.release_date,
        nb_tracks = excluded.nb_tracks,
        record_type = excluded.record_type,
        saved_at = excluded.saved_at";

impl Database {
    pub fn list_saved_albums(&self) -> DomainResult<Vec<StoredSavedAlbum>> {
        let conn = self.lock()?;
        let mut stmt = conn
            .prepare(
                "SELECT album_id, title, artist_name, cover_url, release_date,
                        nb_tracks, record_type, saved_at
                 FROM saved_albums ORDER BY saved_at DESC, album_id ASC",
            )
            .map_err(|e| storage_err("prepare list_saved_albums", e))?;
        let rows = stmt
            .query_map([], |r| {
                Ok(StoredSavedAlbum {
                    album_id: r.get(0)?,
                    title: r.get(1)?,
                    artist_name: r.get(2)?,
                    cover_url: r.get(3)?,
                    release_date: r.get(4)?,
                    nb_tracks: r.get::<_, i64>(5)?.max(0) as u32,
                    record_type: r.get(6)?,
                    saved_at: r.get::<_, i64>(7)?.max(0) as u64,
                })
            })
            .map_err(|e| storage_err("query list_saved_albums", e))?;
        rows.collect::<Result<Vec<_>, _>>()
            .map_err(|e| storage_err("read list_saved_albums", e))
    }

    pub fn is_album_saved(&self, album_id: &str) -> DomainResult<bool> {
        let conn = self.lock()?;
        conn.query_row(
            "SELECT EXISTS(SELECT 1 FROM saved_albums WHERE album_id = ?1)",
            params![album_id],
            |r| r.get(0),
        )
        .map_err(|e| storage_err("is_album_saved", e))
    }

    pub fn upsert_saved_album(&self, a: &StoredSavedAlbum) -> DomainResult<()> {
        let conn = self.lock()?;
        conn.execute(
            UPSERT_SQL,
            params![
                a.album_id,
                a.title,
                a.artist_name,
                a.cover_url,
                a.release_date,
                i64::from(a.nb_tracks),
                a.record_type,
                a.saved_at as i64
            ],
        )
        .map_err(|e| storage_err("upsert_saved_album", e))?;
        Ok(())
    }

    pub fn delete_saved_album(&self, album_id: &str) -> DomainResult<()> {
        let conn = self.lock()?;
        conn.execute(
            "DELETE FROM saved_albums WHERE album_id = ?1",
            params![album_id],
        )
        .map_err(|e| storage_err("delete_saved_album", e))?;
        Ok(())
    }

    pub fn replace_saved_albums(&self, all: &[StoredSavedAlbum]) -> DomainResult<()> {
        let mut conn = self.lock()?;
        let tx = conn
            .transaction()
            .map_err(|e| storage_err("replace_saved_albums transaction", e))?;
        tx.execute("DELETE FROM saved_albums", [])
            .map_err(|e| storage_err("replace_saved_albums delete", e))?;
        {
            let mut stmt = tx
                .prepare(UPSERT_SQL)
                .map_err(|e| storage_err("replace_saved_albums prepare", e))?;
            for a in all {
                stmt.execute(params![
                    a.album_id,
                    a.title,
                    a.artist_name,
                    a.cover_url,
                    a.release_date,
                    i64::from(a.nb_tracks),
                    a.record_type,
                    a.saved_at as i64
                ])
                .map_err(|e| storage_err("replace_saved_albums insert", e))?;
            }
        }
        tx.commit()
            .map_err(|e| storage_err("replace_saved_albums commit", e))
    }

    pub fn clear_saved_albums(&self) -> DomainResult<()> {
        let conn = self.lock()?;
        conn.execute("DELETE FROM saved_albums", [])
            .map_err(|e| storage_err("clear_saved_albums", e))?;
        Ok(())
    }

    pub fn add_recent_search(&self, query: &str) -> DomainResult<()> {
        let query = query.trim();
        if query.is_empty() {
            return Ok(());
        }
        let mut conn = self.lock()?;
        let tx = conn
            .transaction()
            .map_err(|e| storage_err("add_recent_search transaction", e))?;
        // Strictly increasing so rapid inserts within one millisecond keep their order.
        tx.execute(
            "INSERT INTO recent_searches (query, searched_at)
             VALUES (?1, MAX(?2, (SELECT COALESCE(MAX(searched_at), 0) + 1 FROM recent_searches)))
             ON CONFLICT(query) DO UPDATE SET searched_at = excluded.searched_at",
            params![query, now_epoch_ms() as i64],
        )
        .map_err(|e| storage_err("add_recent_search upsert", e))?;
        tx.execute(
            "DELETE FROM recent_searches WHERE query NOT IN (
                SELECT query FROM recent_searches ORDER BY searched_at DESC LIMIT ?1)",
            params![RECENT_SEARCHES_LIMIT],
        )
        .map_err(|e| storage_err("add_recent_search trim", e))?;
        tx.commit()
            .map_err(|e| storage_err("add_recent_search commit", e))
    }

    pub fn recent_searches(&self) -> DomainResult<Vec<String>> {
        let conn = self.lock()?;
        let mut stmt = conn
            .prepare("SELECT query FROM recent_searches ORDER BY searched_at DESC")
            .map_err(|e| storage_err("prepare recent_searches", e))?;
        let rows = stmt
            .query_map([], |r| r.get::<_, String>(0))
            .map_err(|e| storage_err("query recent_searches", e))?;
        rows.collect::<Result<Vec<_>, _>>()
            .map_err(|e| storage_err("read recent_searches", e))
    }

    pub fn remove_recent_search(&self, query: &str) -> DomainResult<()> {
        let conn = self.lock()?;
        conn.execute(
            "DELETE FROM recent_searches WHERE query = ?1",
            params![query.trim()],
        )
        .map_err(|e| storage_err("remove_recent_search", e))?;
        Ok(())
    }

    pub fn clear_recent_searches(&self) -> DomainResult<()> {
        let conn = self.lock()?;
        conn.execute("DELETE FROM recent_searches", [])
            .map_err(|e| storage_err("clear_recent_searches", e))?;
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::Database;

    fn album(id: &str, saved_at: u64) -> StoredSavedAlbum {
        StoredSavedAlbum {
            album_id: id.into(),
            title: format!("Album {id}"),
            artist_name: "Artist".into(),
            cover_url: None,
            release_date: Some("2020-01-01".into()),
            nb_tracks: 10,
            record_type: Some("album".into()),
            saved_at,
        }
    }

    #[test]
    fn migration_v9_creates_tables() {
        let db = Database::in_memory().unwrap();
        let conn = db.lock().unwrap();
        let v: i32 = conn
            .query_row("PRAGMA user_version;", [], |r| r.get(0))
            .unwrap();
        assert_eq!(v, 9);
        for t in ["saved_albums", "recent_searches"] {
            let n: i32 = conn
                .query_row(
                    "SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name=?1",
                    [t],
                    |r| r.get(0),
                )
                .unwrap();
            assert_eq!(n, 1, "{t}");
        }
    }

    #[test]
    fn replace_saved_albums_is_atomic_and_ordered() {
        let db = Database::in_memory().unwrap();
        for (i, id) in ["a", "b", "c"].iter().enumerate() {
            db.upsert_saved_album(&album(id, 100 + i as u64)).unwrap();
        }
        db.replace_saved_albums(&[album("x", 10), album("y", 20)])
            .unwrap();
        let list = db.list_saved_albums().unwrap();
        let ids: Vec<_> = list.iter().map(|a| a.album_id.as_str()).collect();
        assert_eq!(ids, ["y", "x"]);
        assert!(db.is_album_saved("x").unwrap());
        assert!(!db.is_album_saved("a").unwrap());
    }

    #[test]
    fn upsert_twice_keeps_one_row() {
        let db = Database::in_memory().unwrap();
        db.upsert_saved_album(&album("a", 1)).unwrap();
        db.upsert_saved_album(&album("a", 2)).unwrap();
        let list = db.list_saved_albums().unwrap();
        assert_eq!(list.len(), 1);
        assert_eq!(list[0].saved_at, 2);
        db.delete_saved_album("a").unwrap();
        assert!(db.list_saved_albums().unwrap().is_empty());
    }

    #[test]
    fn recent_searches_dedup_and_cap() {
        let db = Database::in_memory().unwrap();
        for i in 0..25 {
            db.add_recent_search(&format!("q{i}")).unwrap();
        }
        db.add_recent_search("q10").unwrap();
        let r = db.recent_searches().unwrap();
        assert_eq!(r.len(), 20);
        assert_eq!(r[0], "q10");
        db.remove_recent_search("q10").unwrap();
        assert_eq!(db.recent_searches().unwrap().len(), 19);
        db.clear_recent_searches().unwrap();
        assert!(db.recent_searches().unwrap().is_empty());
    }

    #[test]
    fn recent_search_blank_ignored() {
        let db = Database::in_memory().unwrap();
        db.add_recent_search("   ").unwrap();
        assert!(db.recent_searches().unwrap().is_empty());
    }
}
