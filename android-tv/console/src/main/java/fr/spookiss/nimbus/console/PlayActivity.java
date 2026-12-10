package fr.spookiss.nimbus.console;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.util.Locale;

/**
 * One game, straight into its emulator, for the home screen (the button on a game's page), without showing the
 * Console:
 *
 *   new Intent("fr.spookiss.nimbus.console.PLAY")
 *       .setClassName("fr.spookiss.nimbus.console", "fr.spookiss.nimbus.console.PlayActivity")
 *       .putExtra("path", <the path column of content://fr.spookiss.nimbus.console.library/games>)
 *
 * Callers need the permission fr.spookiss.nimbus.console.LIBRARY. Started for a result (without NEW_TASK), it answers
 * RESULT_OK once the emulator is on its way, or RESULT_CANCELED with an extra "error": "no-access" (the Console cannot
 * read the games), "missing-game" (no such file any more), "unknown-game" (not a game of Console/),
 * "missing-emulator" (with extras "emulator", its name, and "store", the package to open in the Play Store) or
 * "failed" (with "message"). Started without a result, it shows the problem as a toast.
 *
 * It finishes at once and stays out of the recent apps: leaving the game comes back to the screen that asked for it.
 */
public class PlayActivity extends Activity {
    static final String ACTION = "fr.spookiss.nimbus.console.PLAY";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Intent result = new Intent();
        String error = play(getIntent().getStringExtra("path"), result);
        if (error == null) {
            setResult(RESULT_OK, result);
        } else {
            result.putExtra("error", error);
            setResult(RESULT_CANCELED, result);
            if (getCallingActivity() == null) {
                Toast.makeText(getApplicationContext(), message(error, result), Toast.LENGTH_LONG).show();
            }
        }
        finish();
    }

    /** Starts the game; null when done, else the error code (details in result). */
    private String play(String path, Intent result) {
        if (!ConsoleActivity.canRead()) return "no-access";
        File game;
        String rel;
        try {
            String root = GameFiles.root().getCanonicalPath() + File.separator;
            game = path == null ? null : new File(path).getCanonicalFile();
            if (game == null || !game.isFile()) return "missing-game";
            if (!game.getPath().startsWith(root)) return "unknown-game";
            rel = game.getPath().substring(root.length());
        } catch (IOException e) {
            return "missing-game";
        }
        ConsoleActivity.Sys sys = ConsoleActivity.SYSTEMS.get(rel.split("/")[0]);
        String name = game.getName();
        String ext = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT) : "";
        if (sys == null || !sys.ext.contains(ext)) return "unknown-game";
        String pkg = ConsoleActivity.installed(this, sys.emulator);
        if (pkg == null) {
            String[] apps = ConsoleActivity.EMULATORS.get(sys.emulator);
            result.putExtra("emulator", sys.emulator).putExtra("store", apps[apps.length - 1]);
            return "missing-emulator";
        }
        try {
            ConsoleActivity.start(this, sys, game, pkg);
            Library.played(this, game.getAbsolutePath());
            return null;
        } catch (ActivityNotFoundException e) {
            result.putExtra("message", "L’émulateur n’a pas pu s’ouvrir (" + pkg + ").");
            return "failed";
        } catch (Exception e) {
            result.putExtra("message", String.valueOf(e.getMessage()));
            return "failed";
        }
    }

    private static String message(String error, Intent result) {
        switch (error) {
            case "no-access": return "La Console n’a pas accès aux jeux : ouvre-la pour l’autoriser.";
            case "missing-game": return "Ce jeu n’est plus dans le dossier Console.";
            case "unknown-game": return "Ce fichier n’est pas un jeu de la Console.";
            case "missing-emulator": return "L’émulateur de ce jeu n’est pas installé : ouvre la Console pour l’installer.";
            default: return String.valueOf(result.getStringExtra("message"));
        }
    }
}
