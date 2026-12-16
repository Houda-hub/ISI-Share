package isi.share.server;

import isi.share.dao.MessageDao;
import isi.share.model.Message;
import isi.share.model.Message.Type;

import java.util.*;
import java.util.stream.Collectors;

/** Recherche dans l'historique et statistiques, avec lambdas et Stream API. */
public class HistoryService {
    private static final int LIMIT = 200;
    private final MessageDao dao;

    public HistoryService(MessageDao dao) { this.dao = dao; }

    public ArrayList<Message> search(String user, String keyword, String author) { return search(user, keyword, author, LIMIT); }

    /** Derniers messages visibles par l'utilisateur (chat public, fichiers, privés le concernant). */
    public ArrayList<Message> recent(String user, int n) { return search(user, "", "", n); }

    public ArrayList<Message> search(String user, String keyword, String author, int limit) {
        String kw = keyword == null ? "" : keyword.trim().toLowerCase();
        String au = author == null ? "" : author.trim();
        List<Message> all = dao.findAll().stream()
                .filter(m -> m.getType() == Type.CHAT || m.getType() == Type.FILE_NOTICE
                        || (m.getType() == Type.PRIVATE && (user.equals(m.getSender()) || user.equals(m.getRecipient()))))
                .filter(m -> kw.isEmpty() || m.getContent().toLowerCase().contains(kw))
                .filter(m -> au.isEmpty() || au.equalsIgnoreCase(m.getSender()))
                .sorted(Comparator.comparing(Message::getTimestamp))
                .collect(Collectors.toList());
        return new ArrayList<>(all.subList(Math.max(0, all.size() - limit), all.size()));
    }

    /** Les n utilisateurs les plus actifs (messages de chat / privés). */
    public Map<String, Long> topSenders(int n) {
        return dao.findAll().stream()
                .filter(m -> m.getType() == Type.CHAT || m.getType() == Type.PRIVATE)
                .collect(Collectors.groupingBy(Message::getSender, Collectors.counting()))
                .entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(n)
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a, LinkedHashMap::new));
    }
}
