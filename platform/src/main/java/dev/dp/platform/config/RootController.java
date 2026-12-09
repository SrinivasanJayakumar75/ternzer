package dev.dp.platform.config;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
public class RootController {

    private final DpProperties props;

    public RootController(DpProperties props) {
        this.props = props;
    }

    /** The API host is not a UI; send humans to the dashboard. */
    @GetMapping("/")
    public ResponseEntity<Void> root() {
        return ResponseEntity.status(302).location(URI.create(props.dashboardUrl())).build();
    }
}
