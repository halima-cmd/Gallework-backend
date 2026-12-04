package gallework_backend.user;

/** Rôles applicatifs, nommés comme les attend le front (ROLE_USER / ROLE_PROFESSEUR / ROLE_ADMIN). */
public enum Role {
    ROLE_USER,
    ROLE_ADMIN,
    /** Professeur : anime les séances en visio et dépose les PDF des formations qui lui sont assignées. */
    ROLE_PROFESSEUR
}
