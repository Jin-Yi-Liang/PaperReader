package sspu.jyl.paperreader.dao;

import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class ScholarshipDao {
  private final Sql db;

  public ScholarshipDao(Sql db) {
    this.db = db;
  }

  public List<Map<String, Object>> listBlog() {
    return db.rows(
        "select b.id,b.title,b.created,a.username,left(b.body,140) excerpt,"
            + "char_length(b.body)>140 truncated from blog b join account a on a.id=b.uid"
            + " order by b.id desc");
  }

  public Map<String, Object> blog(long id) {
    return db.one(
        "select b.id,b.title,b.created,a.username,b.body from blog b join account a on"
            + " a.id=b.uid where b.id=?",
        id);
  }

  public void publish(long uid, String title, String body) {
    db.exec("insert into blog(uid,title,body) values(?,?,?)", uid, title, body);
  }

  public void recordDoi(long paper, String doi) {
    db.exec("insert ignore into identifier values(?,'DOI',?)", paper, doi);
  }

  public List<Map<String, Object>> publication(long paper, String url) {
    return db.rows("select id from publication where paper=? and url=?", paper, url);
  }

  public void addPublication(long paper, String venue, String url) {
    db.exec("insert into publication(paper,venue,url) values(?,?,?)", paper, venue, url);
  }

  public void lockPaper(long paper, String title) {
    db.one("select id from paper where id=? and active and title=? for update", paper, title);
  }

  public void removeForumReviews(long paper, String url) {
    db.exec("delete from review where paper=? and left(url,char_length(?))=?", paper, url, url);
  }

  public long addReview(long paper, String body, String url) {
    return db.insert("insert into review(paper,body,url) values(?,?,?)", paper, body, url);
  }

  public void addResponse(long review, String body, String url) {
    db.exec("insert into response(review,body,url) values(?,?,?)", review, body, url);
  }

  public List<Map<String, Object>> publications(long paper) {
    return db.rows("select * from publication where paper=?", paper);
  }

  public List<Map<String, Object>> reviews(long paper) {
    return db.rows("select * from review where paper=?", paper);
  }

  public List<Map<String, Object>> responses(long paper) {
    return db.rows(
        "select s.* from response s join review r on s.review=r.id where r.paper=?", paper);
  }
}
