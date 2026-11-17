package app.repository;

public class EntityNotFoundException extends DataAccessException {

    public EntityNotFoundException(String entity, Object id) {
        super(entity + " " + id + " does not exist");
    }
}
