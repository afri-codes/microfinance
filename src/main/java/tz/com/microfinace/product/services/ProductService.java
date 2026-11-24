package tz.com.microfinace.product.services;

import tz.com.microfinace.auth.services.AuthContext;
import tz.com.microfinace.product.dto.*;
import tz.com.microfinace.product.entities.ProductFamily;
import tz.com.microfinace.product.entities.ProductStatus;

import java.util.List;
import java.util.UUID;

/**
 * Product factory (BP-05): products are designed as draft versions, simulated, submitted, and published by a different
 * user; published versions never change. Configuring and publishing are separate permissions.
 */
public interface ProductService {

    List<ProductResponse> getProducts(ProductFamily family, ProductStatus status, AuthContext ctx);

    ProductResponse getProduct(UUID productId, AuthContext ctx);

    /** Creates the product with version 1 as a DRAFT. */
    ProductResponse createProduct(ProductRequest request, AuthContext ctx);

    VersionResponse getVersion(UUID productId, int versionNo, AuthContext ctx);

    /** New DRAFT copied from the latest version; refused while another draft or review is open. */
    VersionResponse createVersion(UUID productId, AuthContext ctx);

    /** Replaces the draft's content; the old and new content are recorded, and the draft must be simulated again. */
    VersionResponse updateVersion(UUID productId, int versionNo, VersionRequest request, AuthContext ctx);

    /** Schedule, APR and sample postings (loans) or a savings projection; a draft remembers that it was simulated. */
    SimulationResult simulate(UUID productId, int versionNo, SimulationRequest request, AuthContext ctx);

    /** Maker step: needs a simulation after the last edit, complete GL mapping and pricing inside the caps. */
    VersionResponse submit(UUID productId, int versionNo, AuthContext ctx);

    /** Checker step: never the maker; sold from the effective date, and the previous version stops the day before. */
    VersionResponse publish(UUID productId, int versionNo, PublishRequest request, AuthContext ctx);

    /** Checker step: back to DRAFT with the reviewer's comment. */
    VersionResponse reject(UUID productId, int versionNo, String comment, AuthContext ctx);

    /** No new sales; existing accounts continue on their version. */
    ProductResponse retire(UUID productId, String reason, AuthContext ctx);

    List<ProductChangeResponse> getHistory(UUID productId, AuthContext ctx);

    ProductPolicyDto getPolicy(AuthContext ctx);

    ProductPolicyDto updatePolicy(ProductPolicyDto request, AuthContext ctx);
}
