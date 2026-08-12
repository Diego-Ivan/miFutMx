package me.diegoivan.miFutMx;

import java.sql.Connection;
import java.sql.DriverManager;

public class DbConnection {
    public static Connection createDbConnection() throws java.sql.SQLException {
        String url = "jdbc:mysql://localhost:3306/proyectoFinalBases";
        String user = "root";
        String password = "notARealPassword";
        return DriverManager.getConnection(url, user, password);
    }
}
