package me.diegoivan.miFutMx;


import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
public class QueryController {
    private final QueryService queryService;

    @Autowired
    public QueryController(QueryService queryService) {
        this.queryService = queryService;
    }

    @CrossOrigin
    @GetMapping("/api/query/")
    public List<RankedDocument> search(@RequestParam String query) {
        return queryService.addQuery(query);
    }
}
