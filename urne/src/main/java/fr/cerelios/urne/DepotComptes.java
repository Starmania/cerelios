package fr.cerelios.urne;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Où l'urne conserve les comptes d'un lancement à l'autre. Un compte n'y contient jamais de mot de
 * passe : seulement son sel et son empreinte PBKDF2.
 */
public interface DepotComptes {

    /**
     * Compte tel qu'il est conservé. {@code sel} et {@code empreinte} sont nuls tant que le compte n'a
     * pas de mot de passe valide, par exemple quand le mail qui le portait n'a pas pu partir.
     */
    record Enregistrement(String identifiant, String adresse, Set<Role> roles, byte[] sel, byte[] empreinte) {

        public Enregistrement {
            Objects.requireNonNull(identifiant, "identifiant");
            Objects.requireNonNull(adresse, "adresse");
            roles = Set.copyOf(Objects.requireNonNull(roles, "roles"));
            if ((sel == null) != (empreinte == null)) {
                throw new IllegalArgumentException("Le sel et l'empreinte vont ensemble");
            }
        }

        public boolean aUnMotDePasse() {
            return empreinte != null;
        }

        /** N'affiche ni le sel ni l'empreinte. */
        @Override
        public String toString() {
            return "Enregistrement[identifiant=" + identifiant + ", roles=" + roles + "]";
        }

        @Override
        public boolean equals(Object autre) {
            return autre instanceof Enregistrement e
                    && identifiant.equals(e.identifiant)
                    && adresse.equals(e.adresse)
                    && roles.equals(e.roles)
                    && Arrays.equals(sel, e.sel)
                    && Arrays.equals(empreinte, e.empreinte);
        }

        @Override
        public int hashCode() {
            return identifiant.hashCode();
        }
    }

    /** Tous les comptes conservés. */
    List<Enregistrement> tous();

    /**
     * Ajoute un compte.
     *
     * @throws IllegalArgumentException si l'identifiant est déjà pris
     */
    void ajouter(Enregistrement compte);

    /** Remplace le sel et l'empreinte du compte ; nuls, le compte n'a plus de mot de passe valide. */
    void changerMotDePasse(String identifiant, byte[] sel, byte[] empreinte);

    /** Dépôt qui ne survit pas à l'arrêt de l'urne : pour les tests. */
    static DepotComptes enMemoire() {
        return new DepotComptes() {
            private final Map<String, Enregistrement> comptes = new ConcurrentHashMap<>();

            @Override
            public List<Enregistrement> tous() {
                return List.copyOf(comptes.values());
            }

            @Override
            public void ajouter(Enregistrement compte) {
                if (comptes.putIfAbsent(compte.identifiant(), compte) != null) {
                    throw new IllegalArgumentException("Identifiant déjà inscrit : " + compte.identifiant());
                }
            }

            @Override
            public void changerMotDePasse(String identifiant, byte[] sel, byte[] empreinte) {
                comptes.computeIfPresent(identifiant,
                        (id, c) -> new Enregistrement(id, c.adresse(), c.roles(), sel, empreinte));
            }
        };
    }
}
