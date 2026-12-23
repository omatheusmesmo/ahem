package dev.omatheusmesmo.ahem.cli.command;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Arguments;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.api.MediaAssetResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "upload", description = "Upload one or more files as media assets")
public class MediaUploadCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Arguments(arity = "1..*", description = "Path of each file to upload")
    List<String> files;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        if (files == null || files.isEmpty()) {
            throw CliException.usage("Pass at least one file to upload");
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (String file : files) {
            Path path = path(file);
            if (!Files.isRegularFile(path)) {
                throw CliException.usage("Not a regular file: " + file);
            }
            MediaAssetResponse asset = session.api().call(session.settings(),
                    (api, authorization) -> api.upload(authorization, path.toFile()));
            rows.add(fields(asset));
        }
        if (rows.size() == 1) {
            session.output().print(rows.getFirst());
        } else {
            session.output().printList(rows);
        }
    }

    static Map<String, Object> fields(MediaAssetResponse asset) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("id", asset.id().toString());
        fields.put("sha256", asset.sha256());
        fields.put("originalFilename", asset.originalFilename());
        fields.put("contentType", asset.contentType());
        fields.put("sizeBytes", asset.sizeBytes());
        fields.put("width", asset.width());
        fields.put("height", asset.height());
        fields.put("durationMs", asset.durationMs());
        fields.put("createdAt", asset.createdAt() == null ? null : asset.createdAt().toString());
        return fields;
    }

    private static Path path(String file) throws CliException {
        try {
            return Path.of(file);
        } catch (RuntimeException e) {
            throw CliException.usage("Invalid file path: " + file);
        }
    }
}
