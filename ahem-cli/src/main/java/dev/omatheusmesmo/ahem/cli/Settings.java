package dev.omatheusmesmo.ahem.cli;

public record Settings(String server, String apiKey) {

    @Override
    public String toString() {
        return "Settings[server=" + server + ", apiKey=" + (apiKey == null ? "none" : "****") + "]";
    }
}
