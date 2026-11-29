package io.sector7.bailey.core.port;

import io.sector7.bailey.core.domain.MediaRef;
import org.jspecify.annotations.Nullable;

public interface VisionPort {

    String describe(MediaRef media, @Nullable String instruction);
}
