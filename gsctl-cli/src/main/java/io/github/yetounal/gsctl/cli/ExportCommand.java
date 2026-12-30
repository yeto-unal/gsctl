package io.github.yetounal.gsctl.cli;

import io.github.yetounal.gsctl.client.GeoServerClient;
import io.github.yetounal.gsctl.config.ConfigLoader;
import io.github.yetounal.gsctl.engine.ExportEngine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

import java.io.PrintWriter;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;

@Command(name = "export", description = "Reverse-engineer a live GeoServer into declarative YAML and style files")
public class ExportCommand implements Callable<Integer> {

    @Spec
    CommandSpec spec;

    @Mixin
    GeoServerOptions gsOptions;

    @Option(names = {"-o", "--out"}, defaultValue = "geoserver.yaml", description = "Output YAML file path")
    Path outputFile;

    @Option(names = {"-w", "--workspace"}, description = "Workspace(s) to export (omit to export all workspaces)")
    List<String> workspaces;

    @Override
    public Integer call() {
        PrintWriter out = spec.commandLine().getOut();
        PrintWriter err = spec.commandLine().getErr();
        try {
            GeoServerClient client = gsOptions.createClient();
            ExportEngine engine = new ExportEngine(new ConfigLoader());
            ExportEngine.ExportResult result = engine.export(client, workspaces, outputFile);

            out.printf("Exported %d workspace(s) to %s (%d style file(s) written).%n",
                    result.workspaceCount(), result.configFile(), result.styleFiles().size());
            return 0;
        } catch (Exception e) {
            err.println("Export failed: " + e.getMessage());
            return 1;
        }
    }
}
