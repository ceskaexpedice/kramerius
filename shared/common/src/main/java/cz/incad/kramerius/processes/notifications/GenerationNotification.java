package cz.incad.kramerius.processes.notifications;

public class GenerationNotification {

    private final String pid;
    private final String user;
    private final String email;
    private final String documentType;
    private final String filename;
    private final String downloadToken;
    private final String downloadCDKToken;
    private final String downloadUrl;
    private final String title;
    private final String author;
    private final String publisher;
    private final String publicationPlace;
    private final String year;
    private final String clientUrl;
    private final String source;
    private final String processId;
    private final String statusUrl;

    private GenerationNotification(Builder builder) {
        this.pid = builder.pid;
        this.user = builder.user;
        this.email = builder.email;
        this.documentType = builder.documentType;
        this.filename = builder.filename;
        this.downloadToken = builder.downloadToken;
        this.downloadCDKToken = builder.downloadCDKToken;
        this.downloadUrl = builder.downloadUrl;
        this.title = builder.title;
        this.author = builder.author;
        this.publisher = builder.publisher;
        this.publicationPlace = builder.publicationPlace;
        this.year = builder.year;
        this.clientUrl = builder.clientUrl;
        this.source = builder.source;
        this.processId = builder.processId;
        this.statusUrl = builder.statusUrl;
    }

    public String getPid() {
        return pid;
    }

    public String getUser() {
        return user;
    }

    public String getEmail() {
        return email;
    }

    public String getDocumentType() {
        return documentType;
    }

    public String getFilename() {
        return filename;
    }

    public String getDownloadToken() {
        return downloadToken;
    }

    public String getDownloadCDKToken() {
        return downloadCDKToken;
    }

    public String getDownloadUrl() {
        return downloadUrl;
    }

    public String getTitle() {
        return title;
    }

    public String getAuthor() { return author; }
    public String getPublisher() { return publisher; }
    public String getPublicationPlace() { return publicationPlace; }
    public String getYear() { return year; }
    public String getClientUrl() { return clientUrl; }

    public String getSource() {
        return source;
    }

    public String getProcessId() { return processId; }
    public String getStatusUrl() { return statusUrl; }

    public static class Builder {
        private String pid;
        private String user;
        private String email;
        private String documentType;
        private String filename;
        private String downloadToken;
        private String downloadCDKToken;
        private String downloadUrl;
        private String title;
        private String author;
        private String publisher;
        private String publicationPlace;
        private String year;
        private String clientUrl;
        private String source;
        private String processId;
        private String statusUrl;


        public Builder pid(String pid) {
            this.pid = pid;
            return this;
        }

        public Builder user(String user) {
            this.user = user;
            return this;
        }

        public Builder email(String email) {
            this.email = email;
            return this;
        }

        public Builder documentType(String documentType) {
            this.documentType = documentType;
            return this;
        }

        public Builder filename(String filename) {
            this.filename = filename;
            return this;
        }

        public Builder downloadToken(String downloadToken) {
            this.downloadToken = downloadToken;
            return this;
        }

        public Builder downloadCDKToken(String downloadCDKToken) {
            this.downloadCDKToken = downloadCDKToken;
            return this;
        }

        public Builder downloadUrl(String downloadUrl) {
            this.downloadUrl = downloadUrl;
            return this;
        }

        public Builder title(String title) {
            this.title = title;
            return this;
        }

        public Builder author(String author) { this.author = author; return this; }
        public Builder publisher(String publisher) { this.publisher = publisher; return this; }
        public Builder publicationPlace(String publicationPlace) { this.publicationPlace = publicationPlace; return this; }
        public Builder year(String year) { this.year = year; return this; }
        public Builder clientUrl(String clientUrl) { this.clientUrl = clientUrl; return this; }

        public Builder source(String source) {
            this.source = source;
            return this;
        }

        public Builder processId(String processId) {
            this.processId = processId;
            return this;
        }

        public Builder statusUrl(String statusUrl) {
            this.statusUrl = statusUrl;
            return this;
        }

        public GenerationNotification build() {
            return new GenerationNotification(this);
        }
    }
}
