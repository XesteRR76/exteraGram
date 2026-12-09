/*

 This is the source code of exteraGram for Android.

 We do not and cannot prevent the use of our code,
 but be respectful and credit the original author.

 Copyright @exteraGram, 2022-2026

 Licensed under the GNU GPL v. 3 or later, with the additional terms
 in ADDITIONAL_TERMS.md at the root of the repository.

*/

package com.exteragram.messenger.api.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `AddedRegDateDTO` (`userId` INTEGER NOT NULL, PRIMARY KEY(`userId`))")
    }
}

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `ProfileDTO` ADD COLUMN `canChangeBadge` INTEGER")
    }
}

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `BoostySubscriberDTO` (`id` INTEGER NOT NULL, `name` TEXT NOT NULL, `totalAmountRub` TEXT NOT NULL, `totalAmountUsd` TEXT NOT NULL, PRIMARY KEY(`id`))")
    }
}

val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `ProfileDTO` ADD COLUMN `number` INTEGER")
    }
}

val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `deleted_messages` (`accountId` INTEGER NOT NULL, `dialogId` INTEGER NOT NULL, `messageId` INTEGER NOT NULL, `senderId` INTEGER NOT NULL, `senderName` TEXT NOT NULL, `text` TEXT NOT NULL, `mediaType` TEXT NOT NULL, `mediaPath` TEXT, `messageDate` INTEGER NOT NULL, `deletedAt` INTEGER NOT NULL, PRIMARY KEY(`accountId`, `dialogId`, `messageId`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_deleted_messages_accountId_dialogId_deletedAt` ON `deleted_messages` (`accountId`, `dialogId`, `deletedAt`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_deleted_messages_accountId_deletedAt` ON `deleted_messages` (`accountId`, `deletedAt`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `edited_messages` (`accountId` INTEGER NOT NULL, `dialogId` INTEGER NOT NULL, `messageId` INTEGER NOT NULL, `versionId` INTEGER NOT NULL, `senderId` INTEGER NOT NULL, `text` TEXT NOT NULL, `mediaType` TEXT NOT NULL, `editDate` INTEGER NOT NULL, `isOriginal` INTEGER NOT NULL, PRIMARY KEY(`accountId`, `dialogId`, `messageId`, `versionId`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_edited_messages_accountId_dialogId_messageId_editDate` ON `edited_messages` (`accountId`, `dialogId`, `messageId`, `editDate`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_edited_messages_accountId_versionId` ON `edited_messages` (`accountId`, `versionId`)")
    }
}