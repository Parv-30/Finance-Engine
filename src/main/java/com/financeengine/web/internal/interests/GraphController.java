package com.financeengine.web.internal.interests;

import com.financeengine.interests.api.GraphAdmin;
import com.financeengine.interests.api.GraphOffException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/interests/graph")
class GraphController {

    private final ObjectProvider<GraphAdmin> graph;

    GraphController(ObjectProvider<GraphAdmin> graph) {
        this.graph = graph;
    }

    /** While there is no such bean, the graph is off. */
    @PostMapping("/rebuild")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void rebuild() {
        GraphAdmin admin = graph.getIfAvailable();
        if (admin == null) {
            throw new GraphOffException("The graph is off");
        }
        admin.rebuild();
    }
}
