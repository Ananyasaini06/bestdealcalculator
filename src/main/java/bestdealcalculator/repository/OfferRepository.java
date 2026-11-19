
package bestdealcalculator.repository;

import bestdealcalculator.model.Offer;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Collection;
import java.util.List;

public interface OfferRepository extends JpaRepository<Offer, Long> {

    List<Offer> findByProduct_IdOrderByPriceAsc(Long productId);

    @EntityGraph(attributePaths = "product")
    List<Offer> findByProduct_IdInOrderByPriceAsc(Collection<Long> productIds);

}
