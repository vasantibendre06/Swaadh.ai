package ai.swaadh.common;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Every id a staff, kitchen or owner screen sends is checked here first. Something that belongs to another
 * restaurant is answered exactly like something that doesn't exist.
 */
@Component
public class Ownership {
    private static final String BY_SESSION = " join table_session s on s.id = x.session_id join dining_table t on t.id = s.table_id ";

    private final JdbcTemplate db;

    Ownership(JdbcTemplate db) {
        this.db = db;
    }

    public void table(long id) {
        check("select restaurant_id from dining_table where id = ?", id, "That table doesn't exist.");
    }

    public void dish(long id) {
        check("select restaurant_id from dish where id = ?", id, "That dish isn't on the menu.");
    }

    public void category(long id) {
        check("select restaurant_id from category where id = ?", id, "That section isn't on the menu.");
    }

    public void order(long id) {
        check("select t.restaurant_id from customer_order x" + BY_SESSION + "where x.id = ?", id, "That order doesn't exist.");
    }

    public void serviceRequest(long id) {
        check("select t.restaurant_id from service_request x" + BY_SESSION + "where x.id = ?", id, "That request doesn't exist.");
    }

    public void returnRequest(long id) {
        check("select t.restaurant_id from return_request x" + BY_SESSION + "where x.id = ?", id, "That request doesn't exist.");
    }

    public void complaint(long id) {
        check("select t.restaurant_id from complaint x" + BY_SESSION + "where x.id = ?", id, "That complaint doesn't exist.");
    }

    public void changeRequest(long id) {
        check("""
                select t.restaurant_id from change_request c join order_item i on i.id = c.order_item_id
                join customer_order x on x.id = i.order_id""" + BY_SESSION + "where c.id = ?", id, "That request doesn't exist.");
    }

    private void check(String sql, long id, String missing) {
        List<Long> owner = db.queryForList(sql, Long.class, id);
        if (owner.isEmpty() || owner.get(0) != Tenant.id()) {
            throw Problem.notFound(missing);
        }
    }
}
