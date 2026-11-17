package app.repository;

/** Removes all user data, for replacing it wholesale from an import. Join a transaction to stay atomic. */
public interface DataWipe {

    void deleteAll();
}
