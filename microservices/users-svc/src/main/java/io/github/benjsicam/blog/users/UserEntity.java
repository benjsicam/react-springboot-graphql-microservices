package io.github.benjsicam.blog.users;

import io.github.benjsicam.blog.data.store.RecordEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.DynamicUpdate;

/**
 * A user's account. Every field may be empty, as the gateway decides what a valid account is. An update sets only the
 * columns it changes, so that the search outbox's trigger, which fires on updates of the indexed columns, does not
 * fire on others.
 */
@Entity
@Table(name = "users")
@DynamicUpdate
public class UserEntity extends RecordEntity {

    private String name;

    /** Unique: one account per email. */
    private String email;

    /** The bcrypt hash of the password. Never cached, and returned only when a select asks for it. */
    private String password;

    private Integer age;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public Integer getAge() {
        return age;
    }

    public void setAge(Integer age) {
        this.age = age;
    }
}
