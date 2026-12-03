// One background thread that runs queued jobs in order (12.1.0 alpha 28: Jolt mesh building, see kb_physics.cpp).
// A job is posted and gets a ticket; wait(ticket) blocks until that job has run. Nothing here knows about Jolt.
// Made with pthread_create (not std::thread) so that a phone that cannot make the thread gets the job run on the caller instead of an abort.
#pragma once
#include <pthread.h>

#include <condition_variable>
#include <deque>
#include <functional>
#include <memory>
#include <mutex>
#include <utility>

#if defined(__linux__)
#include <sys/resource.h>
#include <sys/syscall.h>
#include <unistd.h>
#endif

namespace kbp {

class Worker {
public:
    struct Ticket {
        std::mutex m;
        std::condition_variable cv;
        bool done = false;
    };
    using Ref = std::shared_ptr<Ticket>;

    Worker() = default;
    Worker(const Worker&) = delete;
    Worker& operator=(const Worker&) = delete;
    ~Worker() { stop(); }

    // Queues fn. The thread is made on the first post. If it cannot be made, fn runs here and now.
    Ref post(std::function<void()> fn) {
        Ref t = std::make_shared<Ticket>();
        bool queued = false;
        {
            std::lock_guard<std::mutex> g(m_);
            if (!quit_ && ensureThread()) {
                q_.push_back(Item{std::move(fn), t});
                queued = true;
            }
        }
        if (queued) {
            cv_.notify_one();
            return t;
        }
        if (fn) fn();
        finish(t);
        return t;
    }

    static void wait(const Ref& t) {
        if (!t) return;
        std::unique_lock<std::mutex> l(t->m);
        t->cv.wait(l, [&] { return t->done; });
    }

    // true when the job of [t] has run (12.1.0 alpha 29: a caller that must not block asks first). A null ticket counts as done.
    static bool isDone(const Ref& t) {
        if (!t) return true;
        std::lock_guard<std::mutex> g(t->m);
        return t->done;
    }

    // Lets the job that is running finish, drops the ones still queued (their tickets count as done), and joins the thread.
    void stop() {
        bool join = false;
        {
            std::lock_guard<std::mutex> g(m_);
            quit_ = true;
            join = started_;
            started_ = false;
        }
        cv_.notify_all();
        if (join) pthread_join(thread_, nullptr);
    }

private:
    struct Item {
        std::function<void()> fn;
        Ref ticket;
    };

    static void finish(const Ref& t) {
        {
            std::lock_guard<std::mutex> g(t->m);
            t->done = true;
        }
        t->cv.notify_all();
    }

    bool ensureThread() {  // m_ is held
        if (started_) return true;
        if (pthread_create(&thread_, nullptr, &Worker::entry, this) != 0) return false;
        started_ = true;
        return true;
    }

    static void* entry(void* self) {
        static_cast<Worker*>(self)->run();
        return nullptr;
    }

    void run() {
#if defined(__linux__) && defined(SYS_gettid)
        // a background build must not take the CPU from the frame that is being drawn
        setpriority(PRIO_PROCESS, (id_t)syscall(SYS_gettid), 10);
#endif
        for (;;) {
            Item item;
            {
                std::unique_lock<std::mutex> l(m_);
                cv_.wait(l, [&] { return quit_ || !q_.empty(); });
                if (quit_) {
                    while (!q_.empty()) {
                        Ref t = std::move(q_.front().ticket);
                        q_.pop_front();
                        l.unlock();
                        finish(t);
                        l.lock();
                    }
                    return;
                }
                item = std::move(q_.front());
                q_.pop_front();
            }
            if (item.fn) item.fn();
            finish(item.ticket);
        }
    }

    std::mutex m_;
    std::condition_variable cv_;
    std::deque<Item> q_;
    pthread_t thread_{};
    bool started_ = false;
    bool quit_ = false;
};

}  // namespace kbp
