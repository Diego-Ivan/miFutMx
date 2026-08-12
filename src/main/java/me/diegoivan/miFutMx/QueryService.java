package me.diegoivan.miFutMx;

import me.diegoivan.miFutMx.Stemming.SnowballStemmer;
import me.diegoivan.miFutMx.Stemming.SpanishStemmer;
import org.springframework.stereotype.Service;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;


@Service
public class QueryService {
    private final Set<String> stopWords;

    public QueryService() throws Throwable {
        var archivo = new File("/home/diegoivan/Documentos/LIS2082 - Bases de Datos Avanzadas/stop words/stop_words_spanish.txt");
        var contenido = Files.readString(archivo.toPath());

        this.stopWords = new HashSet<>();

        contenido.lines().forEach(stopWords::add);
    }

    public ArrayList<RankedDocument> addQuery(String userQuery) {
        String sqlQuery = "INSERT INTO Query (valor) VALUES (?)";
        String finalQuery = limpiarQuery(userQuery);
        var stemmer = new SpanishStemmer();
        try (
                Connection connection = DbConnection.createDbConnection();
                PreparedStatement stmt = connection.prepareStatement(sqlQuery, PreparedStatement.RETURN_GENERATED_KEYS);
        ) {
            stmt.setString(1, userQuery);

            stmt.executeUpdate();
            ResultSet ids = stmt.getGeneratedKeys();
            ids.next();
            int queryId = ids.getInt(1);

            List<String> lemas = lematizarQuery(finalQuery, stemmer);
            lemas = lemas.stream().filter(l -> filtrarSegunTerms(l, connection)).toList();
            HashMap<String, Double> conteo = crearConteo(lemas);

            poblarTablaHas(queryId, conteo, connection);

            ResultSet results = obtainDocuemntsWithJaccard(connection, queryId);

            ArrayList<RankedDocument> documentos = new ArrayList<>();

            while (results.next()) {
                var titulo = results.getString(1);
                var url = results.getString(2);
                var distance = results.getDouble(3);

                documentos.add(new RankedDocument(titulo, url, distance));
            }

            return documentos;

        } catch (Throwable e) {
            throw new RuntimeException(e);
        }
    }

    private ResultSet obtainDocuemntsWithJaccard(Connection connection, int queryId) throws SQLException {
        String selectionQuery = """
                    SELECT
                        d.titulo,
                        d.url,
                        SUM(
                                CASE
                                    WHEN tq.freq IS NULL THEN 0
                                    WHEN td.freq IS NULL THEN 0
                                    ELSE LEAST(td.freq, tq.freq)
                                    END
                        ) /
                        SUM(
                                GREATEST(
                                        COALESCE(td.freq, 0),
                                        COALESCE(tq.freq, 0)
                                )
                        ) AS jaccard
                    FROM Document d
                             JOIN (
                        SELECT DISTINCT term
                        FROM HasQuery
                        WHERE queryId = ?
                    
                        UNION
                    
                        SELECT term
                        FROM Has
                    ) terms
                             LEFT JOIN Has td
                                       ON td.docId = d.docId
                                           AND td.term = terms.term
                             LEFT JOIN HasQuery tq
                                       ON tq.term = terms.term
                                           AND tq.queryId = ?
                    GROUP BY d.docId, d.titulo, d.url
                    ORDER BY jaccard DESC;""";

        PreparedStatement rankStmt = connection.prepareStatement(selectionQuery);
        rankStmt.setInt(1, queryId);
        rankStmt.setInt(2, queryId);
        return rankStmt.executeQuery();
    }

    private ResultSet obtainDocumentsWithEuclideanDistance(Connection connection, int queryId) throws SQLException {
        String euclideanSelection = "select d.titulo, d.url, sqrt( sum( pow(td.freq - tq.freq, 2 ) ) ) as root from HasQuery tq, Has td, Document d, Query q where td.term = tq.term and d.docId = td.docId and q.queryId = tq.queryId AND q.queryId = ? GROUP BY d.docId, d.titulo ORDER BY root ASC;";

        PreparedStatement rankStmt = connection.prepareStatement(euclideanSelection);
        rankStmt.setInt(1, queryId);
        return rankStmt.executeQuery();
    }

    private void poblarTablaHas(int queryId, HashMap<String, Double> conteo, Connection connection) throws SQLException {
        String insertionQuery = "INSERT INTO HasQuery (queryId, term, freq) VALUES (?, ?, ?)";
        for (String termino : conteo.keySet()) {
            double frecuencia = conteo.get(termino);

            PreparedStatement stmt = connection.prepareStatement(insertionQuery);
            stmt.setInt(1, queryId);
            stmt.setString(2, termino);
            stmt.setDouble(3, frecuencia);

            stmt.execute();
        }
    }

    private HashMap<String, Double> crearConteo(List<String> lemas) {
        var conteoLemas = new HashMap<String, Double>();
        double totalLemas = 0.0;

        for (var lema : lemas) {
            if (lema.isBlank()) {
                continue;
            }
            totalLemas += 1;
            if (conteoLemas.containsKey(lema)) {
                conteoLemas.put(lema, conteoLemas.get(lema) + 1);
            } else {
                conteoLemas.put(lema, 1.0);
            }
        }

        double finalTotalLemas = totalLemas;
        conteoLemas.replaceAll((t, v) -> v / finalTotalLemas);

        return conteoLemas;
    }

    private boolean filtrarSegunTerms(String lema, Connection connection) {
        try(
            PreparedStatement stmt = connection.prepareStatement("SELECT 1 FROM Term WHERE term = ?");
            ) {
            stmt.setString(1, lema);
            ResultSet res = stmt.executeQuery();
            return res.next();
        }
        catch (Exception e) {
            throw new RuntimeException(e);
        }

    }

    private String limpiarQuery(String query) {
        var finales = Arrays.stream(query.split(" ")).filter(palabra ->
                !palabra.isBlank() && !stopWords.contains(palabra)
        ).toList();

        boolean first = true;
        StringBuilder lineaFinal = new StringBuilder();
        for (var palabra : finales) {
            if (!first) {
                lineaFinal.append(" ");
            }
            lineaFinal.append(palabra);
            first = false;
        }
        return lineaFinal.toString();
    }

    private List<String> lematizarQuery(String initialString, SnowballStemmer stemmer) throws Throwable {
        InputStream instream = new ByteArrayInputStream(initialString.getBytes());

        Reader reader = new InputStreamReader(instream, StandardCharsets.UTF_8);
        reader = new BufferedReader(reader);

        var foundWords = new ArrayList<String>();

        char[] input = new char[8];
        int length = 0;
        int character;

        while ((character = reader.read()) != -1) {
            char ch = (char) character;

            /* Terminamos de leer una palabra, lematizamos */
            if (Character.isWhitespace(ch)) {
                if (length > 0) {
                    var word = lemmatize_word(stemmer, input, length);
                    foundWords.add(word);
                    length = 0;
                }
            } else {
                if (length == input.length) {
                    input = Arrays.copyOf(input, length * 2);
                }
                input[length++] = Character.isAlphabetic(ch) ? Character.toLowerCase(ch) : ch;
            }
        }

        if (length > 0) {
            var word = lemmatize_word(stemmer, input, length);
            foundWords.add(word);
        }

        instream.close();

        return foundWords;
    }

    private static String lemmatize_word(SnowballStemmer stemmer, char[] input, int length) {
        stemmer.setCurrent(input, length);
        var _wasStemmed = stemmer.stem();
        var bytes = Arrays.copyOf(stemmer.getCurrentBuffer(), stemmer.getCurrentBufferLength());
        return new String(bytes);
    }
}
