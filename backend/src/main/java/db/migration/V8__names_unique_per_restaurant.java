package db.migration;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * Dish names, section names and table numbers were unique across the whole database. Now two restaurants may both
 * have a "Masala Dosa" and a table 1. The old rules were created without names, and H2 and PostgreSQL name them
 * differently, so this looks the names up instead of guessing them.
 */
public class V8__names_unique_per_restaurant extends BaseJavaMigration {
    @Override
    public void migrate(Context context) throws Exception {
        Connection db = context.getConnection();
        dropSingleColumnUnique(db, "category", "name");
        dropSingleColumnUnique(db, "dish", "name");
        dropSingleColumnUnique(db, "dining_table", "table_number");
        try (Statement s = db.createStatement()) {
            for (String table : new String[] {"dining_table", "category", "dish"}) {
                s.execute("alter table " + table + " alter column restaurant_id set not null");
            }
            s.execute("alter table category add constraint category_name_per_restaurant unique (restaurant_id, name)");
            s.execute("alter table dish add constraint dish_name_per_restaurant unique (restaurant_id, name)");
            s.execute("alter table dining_table add constraint table_number_per_restaurant unique (restaurant_id, table_number)");
        }
    }

    private static void dropSingleColumnUnique(Connection db, String table, String column) throws Exception {
        List<String> names = new ArrayList<>();
        try (PreparedStatement q = db.prepareStatement("""
                select tc.constraint_name from information_schema.table_constraints tc
                join information_schema.key_column_usage k
                  on k.constraint_name = tc.constraint_name and k.table_name = tc.table_name
                where tc.constraint_type = 'UNIQUE' and lower(tc.table_name) = ?
                group by tc.constraint_name
                having count(*) = 1 and max(lower(k.column_name)) = ?""")) {
            q.setString(1, table);
            q.setString(2, column);
            try (ResultSet rs = q.executeQuery()) {
                while (rs.next()) {
                    names.add(rs.getString(1));
                }
            }
        }
        if (names.isEmpty()) {
            throw new IllegalStateException("No unique rule found on " + table + "." + column);
        }
        try (Statement s = db.createStatement()) {
            for (String name : names) {
                s.execute("alter table " + table + " drop constraint \"" + name.replace("\"", "") + "\"");
            }
        }
    }
}
