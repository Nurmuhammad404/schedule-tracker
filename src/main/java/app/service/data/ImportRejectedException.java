package app.service.data;

import java.util.List;

/** The file cannot be imported; {@link #problems()} lists every issue found, each with its location. */
public class ImportRejectedException extends IllegalArgumentException {

    private final List<String> problems;

    public ImportRejectedException(List<String> problems) {
        super(problems.size() == 1 ? problems.getFirst() : problems.size() + " problems, first: " + problems.getFirst());
        this.problems = List.copyOf(problems);
    }

    public List<String> problems() {
        return problems;
    }
}
