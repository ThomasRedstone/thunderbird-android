package com.fsck.k9.storage;


import android.database.sqlite.SQLiteDatabase;

import com.fsck.k9.K9;
import com.fsck.k9.core.BuildConfig;
import com.fsck.k9.mailstore.LockableDatabase.SchemaDefinition;
import com.fsck.k9.mailstore.MigrationsHelper;
import com.fsck.k9.storage.messages.FrameworkSQLiteDatabase;
import com.fsck.k9.storage.migrations.Migrations;
import net.thunderbird.components.core.logging.Logger;


class StoreSchemaDefinition implements SchemaDefinition {
    private static final String TAG = "StoreSchemaDefinition";

    static final int DB_VERSION = StoreSchema.DB_VERSION;

    private final MigrationsHelper migrationsHelper;
    private final Logger logger;


    StoreSchemaDefinition(MigrationsHelper migrationsHelper, Logger logger) {
        this.migrationsHelper = migrationsHelper;
        this.logger = logger;
    }

    @Override
    public int getVersion() {
        return DB_VERSION;
    }

    @Override
    public void doDbUpgrade(final SQLiteDatabase db) {
        try {
            upgradeDatabase(db);
        } catch (Exception e) {
            if (BuildConfig.DEBUG) {
                throw new Error("Exception while upgrading database", e);
            }

            logger.error(TAG, e, () -> "Exception while upgrading database. Resetting the DB to v0");
            db.setVersion(0);
            upgradeDatabase(db);
        }
    }

    private void upgradeDatabase(final SQLiteDatabase db) {
        int oldVersion = db.getVersion();
        logger.info(TAG, null, () -> "Upgrading database from version " + oldVersion + " to version " + DB_VERSION);

        db.beginTransaction();
        try {
            if (db.getVersion() > DB_VERSION) {
                String accountUuid = migrationsHelper.getAccount().getId().toString();
                throw new AssertionError("Database downgrades are not supported. " +
                        "Please fix the account database '" + accountUuid + "' manually or " +
                        "clear app data.");
            }

            // We only support upgrades from K-9 Mail 5.301. For upgrades from earlier versions we start from scratch.
            if (db.getVersion() < 61) {
                StoreSchema.createFromScratch(new FrameworkSQLiteDatabase(db));
            } else {
                Migrations.upgradeDatabase(db, migrationsHelper, logger);
            }

            db.setVersion(DB_VERSION);

            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }

        if (db.getVersion() != DB_VERSION) {
            throw new RuntimeException("Database upgrade failed!");
        }
    }
}
