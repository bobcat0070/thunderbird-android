package com.fsck.k9.mailstore;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.InputStream;

import com.fsck.k9.mail.internet.SizeAware;
import net.thunderbird.core.common.exception.MessagingException;


/**
 * An attachment whose contents are contained in a file.
 */
public class TempFileBody extends BinaryAttachmentBody implements SizeAware {
    private final File mFile;

    public TempFileBody(String filename) {
        mFile = new File(filename);
    }

    @Override
    public InputStream getInputStream() throws MessagingException {
        try {
            return new FileInputStream(mFile);
        } catch (FileNotFoundException e) {
            // Passing for an empty file would send or save an empty attachment without anyone noticing.
            throw new MessagingException("Attachment file is missing", e);
        }
    }

    @Override
    public long getSize() {
        return mFile.length();
    }
}
