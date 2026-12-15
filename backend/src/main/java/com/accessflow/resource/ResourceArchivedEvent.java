package com.accessflow.resource;

import java.util.UUID;

/**
 * Published inside the archiving transaction. Listeners in the grant and request modules revoke
 * live grants and cancel open requests synchronously, so archiving is all-or-nothing while the
 * resource module stays unaware of those modules.
 */
public record ResourceArchivedEvent(UUID resourceId, String resourceName, UUID actorId, String actorEmail) {
}
