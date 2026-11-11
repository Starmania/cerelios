package fr.cerelios.protocole;

/**
 * Contextes des preuves échangées entre les clients et l'urne : le prouveur et le vérifieur
 * doivent calculer le même, sinon la preuve est refusée.
 */
public final class Contextes {

    private Contextes() {}

    /**
     * Contexte de la preuve de Schnorr jointe à la part publique de {@code scrutateur}. La part est
     * publiée avant le lancement du référendum, qui n'a donc pas encore d'identifiant : la preuve
     * est liée au scrutateur, et ne vaut pas pour un autre compte.
     */
    public static String publicationPart(String scrutateur) {
        return "publication-part/" + scrutateur;
    }

    /**
     * Contexte de la preuve de Chaum-Pedersen jointe au déchiffrement partiel de {@code scrutateur}
     * pour le référendum {@code idReferendum} : elle ne vaut ni pour un autre référendum, ni pour un
     * autre compte.
     */
    public static String dechiffrement(String idReferendum, String scrutateur) {
        return "dechiffrement/" + idReferendum + "/" + scrutateur;
    }
}
