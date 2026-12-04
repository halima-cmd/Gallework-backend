package gallework_backend.formation;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Embeddable
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class Testimonial {

    @Column(name = "author", nullable = false, length = 150)
    private String name;

    @Column(nullable = false)
    private int stars;

    @Column(name = "text", nullable = false, length = 2000)
    private String text;
}
